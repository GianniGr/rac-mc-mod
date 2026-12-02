package com.github.giannigr.racmc.novalis.terrain;

import com.github.giannigr.racmc.RacMcConstants;
import com.mojang.serialization.MapCodec;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Generates the authored Novalis terrain during vanilla chunk creation only. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisTerrainGenerator extends ChunkGenerator {
    private static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "novalis_terrain");
    private static final MapCodec<NovalisTerrainGenerator> CODEC =
            Biome.CODEC.fieldOf("biome").xmap(NovalisTerrainGenerator::new, generator -> generator.biome).stable();
    private final Holder<Biome> biome;

    NovalisTerrainGenerator(Holder<Biome> biome) {
        super(new FixedBiomeSource(biome));
        this.biome = biome;
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.CHUNK_GENERATOR, ID, () -> CODEC);
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(
            Blender blender, RandomState random, StructureManager structures, ChunkAccess chunk) {
        var chunkPos = chunk.getPos();
        if (!NovalisTerrainLayout.containsChunk(chunkPos)) {
            return CompletableFuture.completedFuture(chunk);
        }

        int bottom = Math.max(chunk.getMinBuildHeight(), NovalisTerrainLayout.MIN_Y);
        int top = Math.min(chunk.getMaxBuildHeight(), NovalisTerrainLayout.MAX_Y);
        if (top <= bottom) {
            return CompletableFuture.completedFuture(chunk);
        }
        var column = new BlockState[top - bottom];
        var pos = new BlockPos.MutableBlockPos();
        // ProtoChunk maintains its worldgen heightmaps as each non-air state is placed.
        for (int x = chunkPos.getMinBlockX(); x <= chunkPos.getMaxBlockX(); x++) {
            for (int z = chunkPos.getMinBlockZ(); z <= chunkPos.getMaxBlockZ(); z++) {
                Arrays.fill(column, Blocks.AIR.defaultBlockState());
                NovalisTerrainLayout.fillColumn(x, z, bottom, column);
                for (int i = 0; i < column.length; i++) {
                    if (!column[i].isAir()) {
                        chunk.setBlockState(pos.set(x, bottom + i, z), column[i], false);
                    }
                }
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor height, RandomState random) {
        int bottom = Math.max(height.getMinBuildHeight(), NovalisTerrainLayout.MIN_Y);
        int top = Math.min(height.getMaxBuildHeight(), NovalisTerrainLayout.MAX_Y);
        if (top <= bottom) {
            return height.getMinBuildHeight();
        }
        var column = new BlockState[top - bottom];
        Arrays.fill(column, Blocks.AIR.defaultBlockState());
        NovalisTerrainLayout.fillColumn(x, z, bottom, column);
        for (int i = column.length - 1; i >= 0; i--) {
            if (type.isOpaque().test(column[i])) {
                return bottom + i + 1;
            }
        }
        return height.getMinBuildHeight();
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor height, RandomState random) {
        int bottom = height.getMinBuildHeight();
        var column = new BlockState[height.getHeight()];
        Arrays.fill(column, Blocks.AIR.defaultBlockState());
        NovalisTerrainLayout.fillColumn(x, z, bottom, column);
        return new NoiseColumn(bottom, column);
    }

    @Override
    public ChunkGeneratorStructureState createState(
            HolderLookup<StructureSet> structureSets, RandomState random, long seed) {
        return ChunkGeneratorStructureState.createForFlat(random, seed, biomeSource, Stream.empty());
    }

    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {}

    @Override
    public void applyCarvers(WorldGenRegion level, long seed, RandomState random, BiomeManager biomes,
                             StructureManager structures, ChunkAccess chunk, GenerationStep.Carving step) {}

    @Override
    public void buildSurface(WorldGenRegion level, StructureManager structures, RandomState random, ChunkAccess chunk) {}

    @Override
    public void spawnOriginalMobs(WorldGenRegion level) {}

    @Override
    public int getMinY() {
        return NovalisTerrainLayout.MIN_Y;
    }

    @Override
    public int getGenDepth() {
        return NovalisTerrainLayout.MAX_Y - NovalisTerrainLayout.MIN_Y;
    }

    @Override
    public int getSeaLevel() {
        return NovalisTerrainLayout.MIN_Y;
    }

    @Override
    public void addDebugScreenInfo(List<String> lines, RandomState random, BlockPos pos) {}
}
