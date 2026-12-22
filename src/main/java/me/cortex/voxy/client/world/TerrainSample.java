package me.cortex.voxy.client.world;

import me.cortex.voxy.common.world.WorldEngine;
import me.cortex.voxy.common.world.WorldSection;
import me.cortex.voxy.common.world.other.Mapper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.jetbrains.annotations.Nullable;

final class TerrainSample {
    final int x, z;
    final int height;
    private final int minSection;
    private final PalettedContainer<BlockState>[] sections;
    private byte[] types;

    private TerrainSample(int x, int z, int minSection, PalettedContainer<BlockState>[] sections) {
        this.x = x;
        this.z = z;
        this.height = sections.length*16;
        this.minSection = minSection;
        this.sections = sections;
    }

    @SuppressWarnings("unchecked")
    static @Nullable TerrainSample of(LevelChunk chunk) {
        var chunkSections = chunk.getSections();
        PalettedContainer<BlockState>[] sections = null;
        for (int i = 0; i < chunkSections.length; i++) {
            if (chunkSections[i] == null || chunkSections[i].hasOnlyAir()) continue;
            if (sections == null) sections = new PalettedContainer[chunkSections.length];
            sections[i] = chunkSections[i].getStates().copy();
        }
        if (sections == null) return null;
        return new TerrainSample(chunk.getPos().x(), chunk.getPos().z(), chunk.getMinSectionY(), sections);
    }

    private static byte getType(BlockState state) {
        if (state.isAir()) return TerrainMatcher.AIR;
        if (state.is(Blocks.BEDROCK)) return TerrainMatcher.BEDROCK;
        if (state.isSolidRender()) return TerrainMatcher.SOLID;
        return state.getFluidState().isEmpty()?TerrainMatcher.AIR:TerrainMatcher.FLUID;
    }

    byte[] types() {
        if (this.types == null) {
            this.types = new byte[256*this.height];
            for (int i = 0; i < this.sections.length; i++) {
                var section = this.sections[i];
                if (section == null) continue;
                for (int column = 0; column < 256; column++) {
                    for (int y = 0; y < 16; y++) {
                        this.types[column*this.height+(i<<4)+y] = getType(section.get(column&15, y, column>>4));
                    }
                }
            }
        }
        return this.types;
    }

    byte @Nullable [] storedTypes(WorldEngine engine) {
        return storedTypes(engine, this.x, this.z, this.minSection, this.sections.length);
    }

    static byte @Nullable [] storedTypes(WorldEngine engine, int x, int z, int minSection, int sectionCount) {
        int height = sectionCount*16;
        var types = new byte[256*height];
        boolean stored = false;
        int previousId = 0;
        byte previousType = TerrainMatcher.AIR;
        for (int i = 0; i < sectionCount; i++) {
            int sectionY = minSection+i;
            var section = engine.acquireIfExists(0, x>>1, sectionY>>1, z>>1);
            if (section == null) continue;
            try {
                long[] data = section._unsafeGetRawDataArray();
                int baseX = (x&1)<<4, baseY = (sectionY&1)<<4, baseZ = (z&1)<<4;
                for (int column = 0; column < 256; column++) {
                    for (int y = 0; y < 16; y++) {
                        int id = Mapper.getBlockId(data[WorldSection.getIndex(baseX+(column&15), baseY+y, baseZ+(column>>4))]);
                        if (id == 0) continue;
                        stored = true;
                        if (id != previousId) {
                            previousId = id;
                            previousType = getType(engine.getMapper().getBlockStateFromBlockId(id));
                        }
                        types[column*height+(i<<4)+y] = previousType;
                    }
                }
            } finally {
                section.release();
            }
        }
        return stored?types:null;
    }
}
