package com.github.giannigr.racmc.levels.rac1.rilgar;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.gameplay.collision.OriginalCollisionGenerator;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionStorage;
import com.mojang.serialization.MapCodec;
import java.io.IOException;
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
import net.minecraft.world.level.ChunkPos;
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

/** Generates the existing course and independent city terrain in ordinary worldgen. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class RilgarTrackGenerator extends ChunkGenerator implements OriginalCollisionGenerator {
    private static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "rilgar_track");
    private static final int MIN_Y = 0;
    private static final int HEIGHT = 160;
    private static final BlockPos RETURN_MARKER = BlockPos.containing(RilgarCity.LANDING);
    private static final MapCodec<RilgarTrackGenerator> CODEC =
            Biome.CODEC.fieldOf("biome").xmap(RilgarTrackGenerator::new, generator -> generator.biome).stable();
    private final Holder<Biome> biome;
    private OriginalCollisionProfile originalProfile;
    private volatile NovalisCollisionIdentity original = NovalisCollisionIdentity.NATIVE;

    private RilgarTrackGenerator(Holder<Biome> biome) {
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
    public void validateOriginal(OriginalCollisionProfile profile, Rac1StaticCollision.Result collision) throws IOException {
        var mesh = collision.mesh();
        if (!RilgarCollisionProfile.supports(profile) || RilgarCity.originalLanding(mesh) == null) {
            throw new IOException("Original Rilgar waterfront arrival is not supported");
        }
        var grid = Stream.concat(RilgarRaceCourse.startGrid().stream(), Stream.of(RilgarRaceCourse.entry(), RilgarRaceCourse.exit()));
        boolean unsafeGrid = grid.map(pose -> RilgarRaceCourse.boardEnvelope(pose.position()))
                .anyMatch(body -> mesh.overlaps(body) || !TriangleMovement.supported(mesh, body));
        if (unsafeGrid || RilgarRaceCourse.recoverySpots().stream().anyMatch(pose ->
                RilgarRaceCourse.fitRecoveryFeet(mesh, pose.position()) == null)) {
            throw new IOException("Original Rilgar course stance is not supported");
        }
    }

    @Override
    public void enableOriginal(OriginalCollisionProfile profile, NovalisCollisionIdentity identity) {
        if (!RilgarCollisionProfile.supports(profile) || original.original() || !identity.original()
                || identity.profile() != profile.version() || !profile.digests().contains(identity.digest())) {
            throw new IllegalStateException("Rilgar generation mode is already fixed or invalid");
        }
        originalProfile = profile;
        original = identity;
    }

    boolean usesOriginalCollision() {
        return original.original();
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(
            Blender blender, RandomState random, StructureManager structures, ChunkAccess chunk) {
        if (usesOriginalCollision()) {
            NovalisCollisionStorage.stamp(originalProfile, chunk, original);
            if (chunk.getPos().equals(new ChunkPos(RETURN_MARKER)) && !chunk.isOutsideBuildHeight(RETURN_MARKER)) {
                chunk.setBlockState(RETURN_MARKER, RilgarLandingBlock.plateState(), false);
            }
            return CompletableFuture.completedFuture(chunk);
        }
        var city = RilgarCityTerrain.cells(chunk.getPos());
        city.forEach((pos, state) -> {
            if (!chunk.isOutsideBuildHeight(pos)) chunk.setBlockState(pos, state, false);
        });
        RilgarCityUpgrade.generated(chunk);
        var state = RilgarTrackBlock.trackState();
        for (BlockPos pos : RilgarTrackLayout.GEOMETRY.pieces(chunk.getPos()).keySet()) {
            if (!chunk.isOutsideBuildHeight(pos)) {
                chunk.setBlockState(pos, state, false);
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor height, RandomState random) {
        int bottom = height.getMinBuildHeight();
        var states = new BlockState[height.getHeight()];
        Arrays.fill(states, Blocks.AIR.defaultBlockState());
        if (usesOriginalCollision()) {
            if (x == RETURN_MARKER.getX() && z == RETURN_MARKER.getZ() && !height.isOutsideBuildHeight(RETURN_MARKER)) {
                states[RETURN_MARKER.getY() - bottom] = RilgarLandingBlock.plateState();
            }
            return new NoiseColumn(bottom, states);
        }
        var chunk = new ChunkPos(x >> 4, z >> 4);
        RilgarCityTerrain.cells(chunk).forEach((pos, cell) -> {
            if (pos.getX() == x && pos.getZ() == z && !height.isOutsideBuildHeight(pos)) {
                states[pos.getY() - bottom] = cell;
            }
        });
        var state = RilgarTrackBlock.trackState();
        for (BlockPos pos : RilgarTrackLayout.GEOMETRY.pieces(chunk).keySet()) {
            if (pos.getX() == x && pos.getZ() == z && !height.isOutsideBuildHeight(pos)) {
                states[pos.getY() - bottom] = state;
            }
        }
        return new NoiseColumn(bottom, states);
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor height, RandomState random) {
        var column = getBaseColumn(x, z, height, random);
        for (int y = height.getMaxBuildHeight() - 1; y >= height.getMinBuildHeight(); y--) {
            if (type.isOpaque().test(column.getBlock(y))) {
                return y + 1;
            }
        }
        return height.getMinBuildHeight();
    }

    @Override
    public ChunkGeneratorStructureState createState(
            HolderLookup<StructureSet> structureSets, RandomState random, long seed) {
        return ChunkGeneratorStructureState.createForFlat(random, seed, biomeSource, Stream.empty());
    }

    @Override
    public void addDebugScreenInfo(List<String> lines, RandomState random, BlockPos pos) {}

    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {}

    @Override
    public void applyCarvers(WorldGenRegion level, long seed, RandomState random, BiomeManager biomes,
                             StructureManager structures, ChunkAccess chunk, GenerationStep.Carving step) {}

    @Override
    public void buildSurface(WorldGenRegion level, StructureManager structures, RandomState random, ChunkAccess chunk) {}

    @Override
    public void spawnOriginalMobs(WorldGenRegion level) {}

    @Override public int getMinY() { return MIN_Y; }
    @Override public int getGenDepth() { return HEIGHT; }
    @Override public int getSeaLevel() { return MIN_Y; }
}
