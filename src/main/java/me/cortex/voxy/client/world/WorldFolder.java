package me.cortex.voxy.client.world;

import me.cortex.voxy.common.Logger;
import me.cortex.voxy.common.config.Serialization;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class WorldFolder {
    private static final String INFO_FILE = "voxy-world.json";

    private static final class Info {
        String dimension;
        boolean singleWorld;
        String mergedInto;
        boolean mergeVerified;
    }

    final String id;
    private final Path path;
    private final Info info;

    private WorldFolder(Path path) {
        this.id = path.getFileName().toString();
        this.path = path;
        this.info = readInfo(path.resolve(INFO_FILE));
    }

    private static Info readInfo(Path file) {
        if (Files.exists(file)) {
            try {
                var info = Serialization.GSON.fromJson(Files.readString(file), Info.class);
                if (info != null) return info;
            } catch (Exception e) {
                Logger.error("Failed to read " + file, e);
            }
        }
        return new Info();
    }

    static WorldFolder get(Path basePath, String id) {
        return new WorldFolder(basePath.resolve(id));
    }

    static List<WorldFolder> list(Path basePath) throws IOException {
        var folders = new ArrayList<WorldFolder>();
        try (var paths = Files.newDirectoryStream(basePath, path->Files.exists(path.resolve("storage")) || Files.exists(path.resolve(INFO_FILE)))) {
            for (var path : paths) {
                folders.add(new WorldFolder(path));
            }
        }
        return folders;
    }

    static void create(Path basePath, String id, ResourceKey<Level> dimension) throws IOException {
        Files.createDirectories(basePath.resolve(id));
        var folder = new WorldFolder(basePath.resolve(id));
        folder.info.singleWorld = true;
        folder.setDimension(dimension);
    }

    boolean exists() {
        return Files.exists(this.path);
    }

    boolean canBe(ResourceKey<Level> dimension) {
        return this.info.dimension == null || this.info.dimension.equals(dimension.identifier().toString());
    }

    void setDimension(ResourceKey<Level> dimension) {
        if (dimension.identifier().toString().equals(this.info.dimension)) return;
        this.info.dimension = dimension.identifier().toString();
        this.save();
    }

    boolean isSingleWorld() {
        return this.info.singleWorld;
    }

    @Nullable String mergedInto() {
        return this.info.mergedInto;
    }

    void setMergedInto(@Nullable String id) {
        this.info.mergedInto = id;
        this.info.mergeVerified = false;
        this.save();
    }

    boolean isMergeVerified() {
        return this.info.mergeVerified;
    }

    void setMergeVerified() {
        this.info.mergeVerified = true;
        this.save();
    }

    private void save() {
        try {
            var temporary = this.path.resolve(INFO_FILE+".tmp");
            Files.writeString(temporary, Serialization.GSON.toJson(this.info));
            Files.move(temporary, this.path.resolve(INFO_FILE), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            Logger.error("Failed to save the info of " + this.path, e);
        }
    }

    long size() {
        long size = 0;
        try (var files = Files.walk(this.path)) {
            for (var file : (Iterable<Path>)files::iterator) {
                if (Files.isRegularFile(file)) size += Files.size(file);
            }
        } catch (IOException | java.io.UncheckedIOException e) {
            Logger.warn("Failed to get the full size of " + this.path, e);
        }
        return size;
    }

    void delete() throws IOException {
        var info = this.path.resolve(INFO_FILE);
        List<Path> files;
        try (var walk = Files.walk(this.path)) {
            files = walk.filter(file->!file.equals(info) && !file.equals(this.path)).sorted(Comparator.reverseOrder()).toList();
        }
        for (var file : files) {
            Files.delete(file);
        }
        Files.deleteIfExists(info);
        Files.delete(this.path);
    }
}
