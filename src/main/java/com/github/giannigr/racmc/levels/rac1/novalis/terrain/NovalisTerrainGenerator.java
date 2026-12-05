package com.github.giannigr.racmc.levels.rac1.novalis.terrain;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.gameplay.collision.OriginalCollisionGenerator;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionStorage;
import com.github.giannigr.racmc.gameplay.movers.platform.NovalisPlatforms;
import com.github.giannigr.racmc.gameplay.worldgen.terrain.NativeTerrainGenerator;
import com.mojang.serialization.MapCodec;
import java.io.IOException;
import java.util.Arrays;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Generates the authored Novalis terrain during vanilla chunk creation only. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisTerrainGenerator extends NativeTerrainGenerator implements OriginalCollisionGenerator {
    private static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "novalis_terrain");
    private static final MapCodec<NovalisTerrainGenerator> CODEC =
            Biome.CODEC.fieldOf("biome").xmap(NovalisTerrainGenerator::new, generator -> generator.biome).stable();
    private record Admission(OriginalCollisionProfile profile, NovalisCollisionIdentity identity) {}

    private volatile Admission admission;
    private volatile boolean crankSills;

    NovalisTerrainGenerator(Holder<Biome> biome) {
        super(biome, NovalisTerrainLayout.MIN_Y, NovalisTerrainLayout.MAX_Y);
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.CHUNK_GENERATOR, ID, () -> CODEC);
    }

    /** Called under the world lock before server levels can use the generator. */
    @Override
    public void enableOriginal(OriginalCollisionProfile profile, NovalisCollisionIdentity identity) {
        if (admission != null || profile != NovalisExteriorProfile.LEGACY
                && !NovalisExteriorProfile.usesTravelMarkersOnly(profile)
                || profile.version() != identity.profile() || !profile.digests().contains(identity.digest())) {
            throw new IllegalStateException("Novalis generation mode is already fixed or invalid");
        }
        admission = new Admission(profile, identity);
    }

    @Override
    public void validateOriginal(OriginalCollisionProfile profile, Rac1StaticCollision.Result collision) throws IOException {
        var mesh = collision.mesh();
        if (!NovalisMeshContacts.supports(mesh, new AABB(.2, 65, .2, .8, 66.8, .8))) {
            throw new IOException("Original Novalis ship arrival is not supported");
        }
        NovalisPlatforms.validateOriginal(mesh);
    }

    public boolean plannedWater(BlockPos pos) {
        if (usesTravelMarkersOnly()) return false;
        var column = new NovalisTerrainLayout.Column(pos.getY(), pos.getY() + 1, true);
        NovalisTerrainLayout.fillColumn(pos.getX(), pos.getZ(), column);
        return !column.states[0].getFluidState().isEmpty();
    }

    /** Recess contacts may use only the generated shape at the same coordinate. */
    public BlockState[] authoredColumn(int x, int z, int bottom, int top) {
        return column(bottom, top).fill(x, z);
    }

    public boolean usesOriginalCollision() {
        return admission != null;
    }

    private boolean usesTravelMarkersOnly() {
        var active = admission;
        return active != null && NovalisExteriorProfile.usesTravelMarkersOnly(active.profile());
    }

    /** Enables the crank footholds for subsequent generation only. */
    public void enableNativeCrankSills() {
        crankSills = !usesOriginalCollision();
    }

    @Override
    protected void generatedTerrain(ChunkAccess chunk) {
        var active = admission;
        if (active != null) NovalisCollisionStorage.stamp(active.profile(), chunk, active.identity());
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    protected boolean containsChunk(ChunkPos pos) {
        return NovalisTerrainLayout.containsChunk(pos);
    }

    @Override
    protected Column column(int bottom, int top) {
        if (usesTravelMarkersOnly()) {
            var states = new BlockState[top - bottom];
            return (x, z) -> {
                Arrays.fill(states, Blocks.AIR.defaultBlockState());
                NovalisTerrainLayout.paintTravel(x, z, bottom, states);
                return states;
            };
        }
        var column = new NovalisTerrainLayout.Column(bottom, top, usesOriginalCollision());
        boolean fitted = crankSills;
        return (x, z) -> {
            NovalisTerrainLayout.fillColumn(x, z, column, fitted);
            return column.states;
        };
    }
}
