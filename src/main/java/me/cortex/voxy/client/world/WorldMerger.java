package me.cortex.voxy.client.world;

import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import me.cortex.voxy.common.voxelization.VoxelizedSection;
import me.cortex.voxy.common.voxelization.WorldVoxilizedSectionMipper;
import me.cortex.voxy.common.world.WorldEngine;
import me.cortex.voxy.common.world.WorldSection;
import me.cortex.voxy.common.world.WorldUpdater;
import me.cortex.voxy.common.world.other.Mapper;

final class WorldMerger {
    private static final long NOT_STORED = Mapper.airWithLight(15);

    private final WorldEngine from, to;
    private final boolean replace;
    private int copied;
    private final Int2IntOpenHashMap blocks = new Int2IntOpenHashMap();
    private final Int2IntOpenHashMap biomes = new Int2IntOpenHashMap();
    private final VoxelizedSection output = VoxelizedSection.createEmpty();

    WorldMerger(WorldEngine from, WorldEngine to, boolean replace) {
        this.from = from;
        this.to = to;
        this.replace = replace;
    }

    int run(Runnable checkpoint) {
        this.from.storage.iteratePositions(0, position->{
            checkpoint.run();
            var source = this.from.acquireIfExists(position);
            if (source == null) throw new IllegalStateException("Failed to load " + WorldEngine.pprintPos(position));
            try {
                var target = this.to.acquire(position);
                try {
                    this.copy(source, target);
                } finally {
                    target.release();
                }
            } finally {
                source.release();
            }
        });
        return this.copied;
    }

    private void copy(WorldSection source, WorldSection target) {
        long[] sourceData = source._unsafeGetRawDataArray();
        long[] targetData = target._unsafeGetRawDataArray();
        for (int i = 0; i < 8; i++) {
            int x = i&1, y = (i>>2)&1, z = (i>>1)&1;
            int base = WorldSection.getIndex(x<<4, y<<4, z<<4);
            if (!isStored(sourceData, base) || (!this.replace && isStored(targetData, base))) continue;

            this.output.setPosition((source.x<<1)|x, (source.y<<1)|y, (source.z<<1)|z);
            int count = 0;
            for (int j = 0; j < 4096; j++) {
                long id = this.translate(sourceData[base+index(j)]);
                count += Mapper.isNotAirInt(id);
                this.output.section[j] = id;
            }
            this.output.lvl0NonAirCount = count;
            WorldVoxilizedSectionMipper.mipSection(this.output, this.to.getMapper());
            WorldUpdater.insertUpdate(this.to, this.output);
            this.copied++;
        }
    }

    private static int index(int block) {
        return WorldSection.getIndex(block&15, block>>8, (block>>4)&15);
    }

    private static boolean isStored(long[] data, int base) {
        for (int i = 0; i < 4096; i++) {
            if (data[base+index(i)] != NOT_STORED) return true;
        }
        return false;
    }

    private long translate(long id) {
        if (Mapper.isAir(id)) return id;
        int block = this.blocks.computeIfAbsent(Mapper.getBlockId(id), old->this.to.getMapper().getIdForBlockState(this.from.getMapper().getBlockStateFromBlockId(old)));
        int biome = this.biomes.computeIfAbsent(Mapper.getBiomeId(id), old->this.to.getMapper().getIdForBiome(this.from.getMapper().getBiomeEntries()[old].biome));
        return Mapper.withBlockBiome(id, block, biome);
    }
}
