package com.github.giannigr.racmc.levels.rac1.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomCollision;
import com.github.giannigr.racmc.gameplay.collision.OriginalCollisionGenerator;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile.Footprint;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionStorage;
import com.mojang.serialization.MapCodec;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Keeps the legacy void generator behavior; a fresh original room generates only its return pad. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisRoomTerrainGenerator extends FlatLevelSource implements OriginalCollisionGenerator {
    public static final OriginalCollisionProfile ORIGINAL = new OriginalCollisionProfile(NovalisGoldRoom.LEVEL, 1,
            new Footprint(-1, 0, -1, 0, 63, 70),
            Set.of("fa57cdf71a6d1391f493d3a22d8724341aad46a3632238e7ade903e110246485"),
            NovalisRoomCollision::load);
    private static final MapCodec<NovalisRoomTerrainGenerator> CODEC = Biome.CODEC.fieldOf("biome")
            .xmap(NovalisRoomTerrainGenerator::new, generator -> generator.settings().getBiome()).stable();
    private static final ChunkPos PAD_CHUNK = new ChunkPos(BlockPos.containing(NovalisGoldRoom.PAD_POSITION));

    private volatile NovalisCollisionIdentity identity = NovalisCollisionIdentity.NATIVE;

    private NovalisRoomTerrainGenerator(Holder<Biome> biome) {
        super(new FlatLevelGeneratorSettings(Optional.of(HolderSet.direct()), biome, List.of()));
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.CHUNK_GENERATOR,
                ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "novalis_gold_room"), () -> CODEC);
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public void validateOriginal(OriginalCollisionProfile profile, Rac1StaticCollision.Result collision) throws IOException {
        var feet = NovalisRoomLayout.ORIGINAL_ARRIVAL;
        var stand = new AABB(feet.x - .3, feet.y, feet.z - .3, feet.x + .3, feet.y + 1.8, feet.z + .3);
        if (profile != ORIGINAL || !settings().getBiome().is(Biomes.THE_VOID)
                || !TriangleMovement.supported(collision.mesh(), stand, 1.0 / 32)) {
            throw new IOException("Original Gold Room arrival is not supported");
        }
    }

    @Override
    public void enableOriginal(OriginalCollisionProfile profile, NovalisCollisionIdentity identity) {
        this.identity = identity;
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Blender blender, RandomState random, StructureManager structures,
                                                       ChunkAccess chunk) {
        var selected = identity;
        if (selected.original()) {
            NovalisCollisionStorage.stamp(ORIGINAL, chunk, selected);
            if (chunk.getPos().equals(PAD_CHUNK)) {
                var block = NovalisCollisionBlock.registeredBlock();
                var floor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
                var surface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
                NovalisRoomLayout.ORIGINAL_PAD_CELLS.forEach((pos, piece) -> {
                    var state = block.stateFor(piece);
                    chunk.setBlockState(pos, state, false);
                    floor.update(pos.getX() & 15, pos.getY(), pos.getZ() & 15, state);
                    surface.update(pos.getX() & 15, pos.getY(), pos.getZ() & 15, state);
                });
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }
}
