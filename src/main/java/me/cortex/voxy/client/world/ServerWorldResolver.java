package me.cortex.voxy.client.world;

import com.mojang.util.UndashedUuid;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import me.cortex.voxy.client.VoxyClientInstance;
import me.cortex.voxy.client.core.IVoxyRenderSystemHolder;
import me.cortex.voxy.common.Logger;
import me.cortex.voxy.common.world.WorldEngine;
import me.cortex.voxy.common.world.service.VoxelIngestService;
import me.cortex.voxy.commonImpl.IWorldGetIdentifier;
import me.cortex.voxy.commonImpl.WorldIdentifier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.DimensionType;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

public final class ServerWorldResolver {
    private static final int SEARCH_RADIUS = 8;
    private static final int WATCH_RADIUS = 4;
    private static final int WATCH_INTERVAL = 5;
    private static final int ENOUGH_CHUNKS = 9;
    private static final int MAX_CHUNKS = 25;
    private static final int MAX_SEARCH_TICKS = 200;
    private static final int RETRY_TICKS = 200;
    private static final int INGEST_PER_TICK = 16;
    private static final int MAX_COMPARED_REGIONS = 32;
    private static final int REGION_LEVEL = 3;

    private final VoxyClientInstance instance;
    private final Path basePath;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("Voxy world resolver").daemon().priority(Thread.MIN_PRIORITY).factory());
    private boolean handledMerged;
    private @Nullable Session session;

    public ServerWorldResolver(VoxyClientInstance instance, Path basePath) {
        this.instance = instance;
        this.basePath = basePath;
    }

    public void tick(@Nullable ClientLevel level) {
        if (this.session != null && this.session.level != level) {
            this.session.cancelled = true;
            this.session = null;
        }
        if (this.session == null && level != null) {
            var identifier = WorldIdentifier.of(level);
            if (identifier == null || identifier.storageId != null) {
                this.session = new Session(level, identifier);
            }
        }
        if (this.session != null) {
            this.session.tick();
        }
    }

    public void shutdown() {
        this.worker.shutdown();
        try {
            if (!this.worker.awaitTermination(30, TimeUnit.SECONDS)) {
                Logger.error("World resolver did not stop in time");
            }
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
    }

    private static final class Candidate {
        private final WorldFolder folder;
        private final WorldIdentifier identifier;
        private final long size;
        private final TerrainMatcher matcher = new TerrainMatcher();
        private @Nullable LongOpenHashSet regions;

        private Candidate(WorldFolder folder, WorldIdentifier identifier) {
            this.folder = folder;
            this.identifier = identifier;
            this.size = folder.size();
        }

        private boolean couldContain(int chunkX, int chunkZ) {
            return this.regions.contains(ChunkPos.pack(chunkX>>4, chunkZ>>4));
        }
    }

    private final class Session {
        private final ClientLevel level;
        private final ResourceKey<Level> key;
        private final @Nullable ResourceKey<DimensionType> dimension;
        private volatile boolean cancelled;

        private @Nullable Future<Runnable> job;
        private @Nullable WorldIdentifier current;
        private @Nullable List<Candidate> candidates;
        private final List<WorldFolder> unverifiedMerges = new ArrayList<>();
        private final String newWorldId = UndashedUuid.toString(UUID.randomUUID());
        private final LongOpenHashSet sampled = new LongOpenHashSet();
        private boolean searching;
        private int searchTicks, pausedTicks;
        private final LongArrayFIFOQueue missedChunks = new LongArrayFIFOQueue();

        private Session(ClientLevel level, @Nullable WorldIdentifier current) {
            this.level = level;
            this.key = level.dimension();
            this.dimension = level.dimensionTypeRegistration().unwrapKey().orElse(null);
            this.current = current;
            this.searching = current == null;
        }

        private void submit(Callable<Runnable> job) {
            if (this.job != null) throw new IllegalStateException();
            this.job = ServerWorldResolver.this.worker.submit(()->this.isStopped()?null:job.call());
        }

        private boolean isStopped() {
            return this.cancelled || ServerWorldResolver.this.worker.isShutdown();
        }

        private void throwIfStopped() {
            if (this.isStopped()) throw new CancellationException();
        }

        private WorldEngine open(WorldIdentifier identifier) {
            this.throwIfStopped();
            var engine = ServerWorldResolver.this.instance.getOrCreate(identifier, true);
            if (engine == null) throw new CancellationException();
            return engine;
        }

        private boolean canStore() {
            return ServerWorldResolver.this.instance.isIngestEnabled(null);
        }

        private void tick() {
            this.ingestMissedChunks();
            if (this.job != null) {
                if (!this.job.isDone()) return;
                var job = this.job;
                this.job = null;
                Runnable action = null;
                try {
                    action = job.get();
                } catch (ExecutionException e) {
                    Logger.error("Failed to find the stored world, trying it again later", e);
                    this.pausedTicks = RETRY_TICKS;
                } catch (InterruptedException e) {
                    throw new RuntimeException(e);
                }
                if (action != null) action.run();
                if (this.job != null) return;
            }
            if (0 < this.pausedTicks) {
                this.pausedTicks--;
            } else if (this.candidates == null) {
                this.submit(this::findCandidates);
            } else if (this.searching) {
                this.search();
            } else if (this.current == null && this.canStore()) {
                this.submit(this::createWorld);
            } else if (this.current == null || this.canStore()) {
                this.watch();
            }
        }

        private Runnable findCandidates() throws IOException {
            var resolver = ServerWorldResolver.this;
            boolean handleMerged = !resolver.handledMerged && this.canStore();
            resolver.handledMerged = true;
            var candidates = new ArrayList<Candidate>();
            for (var folder : WorldFolder.list(resolver.basePath)) {
                this.throwIfStopped();
                if (this.current != null && folder.id.equals(this.current.getWorldId())) continue;
                var mergedInto = folder.mergedInto();
                if (mergedInto != null && !mergedInto.equals(folder.id)) {
                    if (WorldFolder.get(resolver.basePath, mergedInto).exists()) {
                        if (handleMerged) this.handleMerged(folder);
                        continue;
                    }
                    if (this.canStore()) folder.setMergedInto(null);
                }
                if (!folder.canBe(this.key)) continue;
                candidates.add(new Candidate(folder, this.identifier(folder.id)));
            }
            candidates.sort(Comparator.comparingLong((Candidate candidate)->candidate.size).reversed());
            return ()->{
                this.candidates = candidates;
                if (candidates.isEmpty()) {
                    this.searching = false;
                }
            };
        }

        private void handleMerged(WorldFolder folder) {
            if (!folder.isMergeVerified()) {
                this.unverifiedMerges.add(folder);
                return;
            }
            Logger.info("Deleting " + folder.id + " since " + folder.mergedInto() + " contains all of it");
            try {
                folder.delete();
            } catch (IOException e) {
                Logger.error("Failed to delete " + folder.id + ", trying it again next time", e);
            }
        }

        private WorldIdentifier identifier(String storageId) {
            return new WorldIdentifier(this.key, 0, this.dimension, storageId);
        }

        private String defaultId() {
            return new WorldIdentifier(this.key, 0, this.dimension).getWorldId();
        }

        private void search() {
            var sample = this.sample(SEARCH_RADIUS, false);
            if (this.sampled.isEmpty()) return;
            boolean isLast = MAX_SEARCH_TICKS <= ++this.searchTicks || MAX_CHUNKS <= this.sampled.size();
            if (sample != null || isLast) {
                this.submit(()->this.search(sample, isLast));
            }
        }

        private @Nullable Runnable search(@Nullable TerrainSample sample, boolean isLast) {
            boolean isEnough = isLast || ENOUGH_CHUNKS <= this.sampled.size();
            Candidate similar = null;
            boolean undecided = false;
            for (var iterator = this.candidates.iterator(); iterator.hasNext();) {
                var candidate = iterator.next();
                if (!this.compare(candidate, sample)) {
                    iterator.remove();
                    continue;
                }
                if (candidate.matcher.chunks() == 0) continue;
                switch (candidate.matcher.result()) {
                    case SAME -> {
                        if (undecided && !isLast) return null;
                        return this.use(candidate);
                    }
                    case SIMILAR -> {
                        if (similar == null) similar = candidate;
                        undecided |= !isEnough;
                    }
                    default -> undecided = true;
                }
            }
            if (!isLast && (!isEnough || undecided)) return null;
            return similar != null?this.use(similar):()->this.searching = false;
        }

        private Runnable createWorld() throws IOException {
            var id = this.defaultId();
            if (WorldFolder.get(ServerWorldResolver.this.basePath, id).exists()) {
                id = this.newWorldId;
            }
            WorldFolder.create(ServerWorldResolver.this.basePath, id, this.key);
            var identifier = this.identifier(id);
            this.open(identifier).releaseRef();
            Logger.info("Found no stored world for " + this.key.identifier() + ", storing it as " + id);
            return ()->this.enter(identifier);
        }

        private Runnable use(Candidate candidate) {
            this.candidates.remove(candidate);
            if (this.canStore()) candidate.folder.setDimension(this.key);
            Logger.info("Recognised " + this.key.identifier() + " as the stored world " + candidate.folder.id);
            return ()->this.enter(candidate.identifier);
        }

        private void enter(WorldIdentifier identifier) {
            this.searching = false;
            this.current = identifier;
            ((IWorldGetIdentifier)this.level).voxy$setIdentifier(identifier);
            var holder = IVoxyRenderSystemHolder.getNullableHolder();
            if (holder != null) {
                holder.voxy$setWorld(this.level);
                holder.voxy$createRenderer();
            }
            this.ingestLoadedChunks();
        }

        private void ingestLoadedChunks() {
            this.missedChunks.clear();
            var player = Minecraft.getInstance().player;
            if (player == null) return;
            int radius = Minecraft.getInstance().options.getEffectiveRenderDistance()+1;
            ChunkPos.rangeClosed(player.chunkPosition(), radius).forEach(position->this.missedChunks.enqueue(position.pack()));
        }

        private void ingestMissedChunks() {
            for (int i = 0; i < INGEST_PER_TICK && !this.missedChunks.isEmpty();) {
                long position = this.missedChunks.dequeueLong();
                var chunk = this.level.getChunkSource().getChunk(ChunkPos.getX(position), ChunkPos.getZ(position), ChunkStatus.FULL, false);
                if (chunk != null) {
                    VoxelIngestService.tryAutoIngestChunk(chunk);
                    i++;
                }
            }
        }

        private void watch() {
            this.pausedTicks = WATCH_INTERVAL;
            if (this.current != null && !this.unverifiedMerges.isEmpty()) {
                var folder = this.unverifiedMerges.removeLast();
                this.submit(()->this.verifyMerge(folder));
                return;
            }
            for (var candidate : this.candidates) {
                if (candidate.regions == null) {
                    this.submit(()->{
                        if (!this.compare(candidate, null)) this.candidates.remove(candidate);
                        return null;
                    });
                    return;
                }
            }
            var sample = this.sample(WATCH_RADIUS, true);
            if (sample != null) {
                this.submit(()->this.watch(sample));
            }
        }

        private @Nullable Runnable watch(TerrainSample sample) throws InterruptedException {
            for (var iterator = this.candidates.iterator(); iterator.hasNext();) {
                var candidate = iterator.next();
                if (!this.compare(candidate, sample)) {
                    iterator.remove();
                    continue;
                }
                if (candidate.matcher.result() == TerrainMatcher.Result.SAME) {
                    if (this.current == null) return this.use(candidate);
                    if (candidate.matcher.isReliable()) return this.unite(candidate);
                }
                if (MAX_CHUNKS <= candidate.matcher.chunks()) iterator.remove();
            }
            return null;
        }

        private @Nullable Runnable unite(Candidate candidate) throws InterruptedException {
            var current = WorldFolder.get(ServerWorldResolver.this.basePath, this.current.getWorldId());
            var currentRegions = this.regions(this.current);
            this.candidates.remove(candidate);
            if (this.contradicts(candidate, currentRegions)) {
                Logger.info("The stored worlds " + current.id + " and " + candidate.folder.id + " only have some terrain in common");
                return null;
            }
            if (!this.isPreferred(candidate, current, currentRegions.size())) {
                return this.merge(candidate.folder, current);
            }
            var use = this.use(candidate);
            return ()->{
                use.run();
                this.submit(()->this.merge(current, candidate.folder));
            };
        }

        private boolean contradicts(Candidate candidate, LongOpenHashSet currentRegions) {
            int minSection = this.level.getMinSectionY(), sectionCount = this.level.getSectionsCount();
            var current = this.open(this.current);
            try {
                var other = this.open(candidate.identifier);
                try {
                    int compared = 0;
                    for (long region : currentRegions) {
                        if (!candidate.regions.contains(region)) continue;
                        if (MAX_COMPARED_REGIONS <= compared) break;
                        this.throwIfStopped();
                        var matcher = new TerrainMatcher();
                        for (int i = 0; i < 64 && matcher.chunks() < ENOUGH_CHUNKS; i++) {
                            int chunk = (i*37)&255;
                            int x = (ChunkPos.getX(region)<<4)+(chunk&15), z = (ChunkPos.getZ(region)<<4)+(chunk>>4);
                            var a = TerrainSample.storedTypes(current, x, z, minSection, sectionCount);
                            var b = a == null?null:TerrainSample.storedTypes(other, x, z, minSection, sectionCount);
                            if (b != null) matcher.add(a, b, sectionCount*16);
                        }
                        if (matcher.result() == TerrainMatcher.Result.DIFFERENT) return true;
                        if (matcher.chunks() != 0) compared++;
                    }
                    return false;
                } finally {
                    other.releaseRef();
                }
            } finally {
                current.releaseRef();
            }
        }

        private boolean isPreferred(Candidate candidate, WorldFolder current, int currentRegions) {
            if (candidate.folder.isSingleWorld() != current.isSingleWorld()) return current.isSingleWorld();
            if (current.isSingleWorld()) {
                if (candidate.folder.id.equals(this.defaultId())) return true;
                if (current.id.equals(this.defaultId())) return false;
            }
            return currentRegions < candidate.regions.size();
        }

        private @Nullable Runnable merge(WorldFolder from, WorldFolder to) throws InterruptedException {
            if (!from.isSingleWorld()) return null;
            int copied = this.copy(from.id, to.id, !to.isSingleWorld());
            from.setMergedInto(to.id);
            Logger.info("Merged the stored world " + from.id + " into " + to.id + ", copied " + copied + " sections");
            return this::ingestLoadedChunks;
        }

        private @Nullable Runnable verifyMerge(WorldFolder folder) throws InterruptedException {
            int copied = this.copy(folder.id, folder.mergedInto(), false);
            if (copied == 0) {
                folder.setMergeVerified();
                return null;
            }
            Logger.info("Copied " + copied + " sections from " + folder.id + " that were missing in " + folder.mergedInto());
            return this::ingestLoadedChunks;
        }

        private int copy(String fromId, String toId, boolean replace) throws InterruptedException {
            var instance = ServerWorldResolver.this.instance;
            var from = this.identifier(fromId);
            while (instance.getNullable(from) instanceof WorldEngine world && world.isWorldUsed()) {
                this.throwIfStopped();
                Thread.sleep(50);
            }

            var source = this.open(from);
            try {
                var target = this.open(this.identifier(toId));
                try {
                    return new WorldMerger(source, target, replace).run(()->{
                        this.throwIfStopped();
                        while (!instance.savingServiceRateLimiter.getAsBoolean()) {
                            LockSupport.parkNanos(1_000_000);
                            this.throwIfStopped();
                        }
                    });
                } finally {
                    target.releaseRef();
                }
            } finally {
                source.releaseRef();
            }
        }

        private LongOpenHashSet regions(WorldIdentifier identifier) {
            var regions = new LongOpenHashSet();
            var engine = this.open(identifier);
            try {
                engine.storage.iteratePositions(REGION_LEVEL, position->{
                    this.throwIfStopped();
                    regions.add(ChunkPos.pack(WorldEngine.getX(position), WorldEngine.getZ(position)));
                });
                return regions;
            } finally {
                engine.releaseRef();
            }
        }

        private boolean compare(Candidate candidate, @Nullable TerrainSample sample) {
            try {
                if (candidate.regions == null) {
                    candidate.regions = this.regions(candidate.identifier);
                }
                if (sample != null && candidate.couldContain(sample.x, sample.z)) {
                    var engine = this.open(candidate.identifier);
                    try {
                        var stored = sample.storedTypes(engine);
                        if (stored != null) {
                            candidate.matcher.add(sample.types(), stored, sample.height);
                        }
                    } finally {
                        engine.releaseRef();
                    }
                }
                return candidate.matcher.result() != TerrainMatcher.Result.DIFFERENT;
            } catch (CancellationException e) {
                throw e;
            } catch (Exception e) {
                Logger.error("Failed to read the stored world " + candidate.folder.id + ", ignoring it", e);
                return false;
            }
        }

        private @Nullable TerrainSample sample(int radius, boolean onlyStored) {
            var player = Minecraft.getInstance().player;
            if (player == null) return null;
            var center = player.chunkPosition();
            for (var position : BlockPos.spiralAround(new BlockPos(center.x(), 0, center.z()), radius, Direction.EAST, Direction.SOUTH)) {
                int x = position.getX(), z = position.getZ();
                if (this.sampled.contains(ChunkPos.pack(x, z))) continue;
                if (onlyStored && this.candidates.stream().noneMatch(candidate->candidate.couldContain(x, z))) continue;
                var chunk = this.level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
                var sample = chunk == null?null:TerrainSample.of(chunk);
                if (sample != null) {
                    this.sampled.add(ChunkPos.pack(x, z));
                    return sample;
                }
            }
            return null;
        }
    }
}
