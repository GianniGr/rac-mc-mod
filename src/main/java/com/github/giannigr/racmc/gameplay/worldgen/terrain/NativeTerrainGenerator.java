package com.github.giannigr.racmc.gameplay.worldgen.terrain;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.StructureSet;

/** Places authored native terrain during chunk creation; reads and visits do not retrofit saved chunks. */
public abstract class NativeTerrainGenerator extends ChunkGenerator {
    protected final Holder<Biome> biome;
    private final int minY;
    private final int maxY;

    protected NativeTerrainGenerator(Holder<Biome> biome, int minY, int maxY) {
        super(new FixedBiomeSource(biome));
        this.biome = biome;
        this.minY = minY;
        this.maxY = maxY;
    }

    protected interface Column {
        /** Fills and returns this scratch column for the requested coordinates. */
        BlockState[] fill(int x, int z);
    }

    protected abstract boolean containsChunk(ChunkPos pos);
    protected abstract Column column(int bottom, int top);
    protected void generatedTerrain(ChunkAccess chunk) {}

    @Override
    public final CompletableFuture<ChunkAccess> fillFromNoise(
            Blender blender, RandomState random, StructureManager structures, ChunkAccess chunk) {
        var chunkPos = chunk.getPos();
        int bottom = Math.max(chunk.getMinBuildHeight(), minY);
        int top = Math.min(chunk.getMaxBuildHeight(), maxY);
        if (top > bottom && containsChunk(chunkPos)) {
            var column = column(bottom, top);
            var pos = new BlockPos.MutableBlockPos();
            for (int x = chunkPos.getMinBlockX(); x <= chunkPos.getMaxBlockX(); x++) {
                for (int z = chunkPos.getMinBlockZ(); z <= chunkPos.getMaxBlockZ(); z++) {
                    var states = column.fill(x, z);
                    for (int i = 0; i < states.length; i++) {
                        if (!states[i].isAir()) {
                            chunk.setBlockState(pos.set(x, bottom + i, z), states[i], false);
                        }
                    }
                }
            }
        }
        generatedTerrain(chunk);
        return CompletableFuture.completedFuture(chunk);
    }

    @Override
    public final int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor height, RandomState random) {
        int bottom = Math.max(height.getMinBuildHeight(), minY);
        int top = Math.min(height.getMaxBuildHeight(), maxY);
        if (top > bottom) {
            var states = column(bottom, top).fill(x, z);
            for (int i = states.length - 1; i >= 0; i--) {
                if (type.isOpaque().test(states[i])) return bottom + i + 1;
            }
        }
        return height.getMinBuildHeight();
    }

    @Override
    public final NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor height, RandomState random) {
        int bottom = height.getMinBuildHeight();
        return new NoiseColumn(bottom, column(bottom, height.getMaxBuildHeight()).fill(x, z));
    }

    @Override
    public final ChunkGeneratorStructureState createState(
            HolderLookup<StructureSet> structureSets, RandomState random, long seed) {
        return ChunkGeneratorStructureState.createForFlat(random, seed, biomeSource, Stream.empty());
    }

    @Override
    public final void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {}

    @Override
    public final void applyCarvers(WorldGenRegion level, long seed, RandomState random, BiomeManager biomes,
                                   StructureManager structures, ChunkAccess chunk, GenerationStep.Carving step) {}

    @Override
    public final void buildSurface(WorldGenRegion level, StructureManager structures, RandomState random, ChunkAccess chunk) {}

    @Override
    public void spawnOriginalMobs(WorldGenRegion level) {}

    @Override
    public final int getMinY() { return minY; }

    @Override
    public final int getGenDepth() { return maxY - minY; }

    @Override
    public final int getSeaLevel() { return minY; }

    @Override
    public final void addDebugScreenInfo(List<String> lines, RandomState random, BlockPos pos) {}
}
