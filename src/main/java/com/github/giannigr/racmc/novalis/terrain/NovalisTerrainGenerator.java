package com.github.giannigr.racmc.novalis.terrain;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.collision.TriangleMesh;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionIdentity;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionStorage;
import com.github.giannigr.racmc.world.NativeTerrainGenerator;
import com.mojang.serialization.MapCodec;
import java.io.IOException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Generates the authored Novalis terrain during vanilla chunk creation only. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisTerrainGenerator extends NativeTerrainGenerator {
    private static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "novalis_terrain");
    private static final MapCodec<NovalisTerrainGenerator> CODEC =
            Biome.CODEC.fieldOf("biome").xmap(NovalisTerrainGenerator::new, generator -> generator.biome).stable();
    private volatile NovalisCollisionIdentity collision = NovalisCollisionIdentity.NATIVE;
    private volatile boolean crankSills;

    NovalisTerrainGenerator(Holder<Biome> biome) {
        super(biome, NovalisTerrainLayout.MIN_Y, NovalisTerrainLayout.MAX_Y);
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.CHUNK_GENERATOR, ID, () -> CODEC);
    }

    /** Called under the world lock before server levels can use the generator. */
    public void enableOriginal(NovalisCollisionIdentity identity) {
        if (collision.original() || !identity.original()) {
            throw new IllegalStateException("Novalis generation mode is already fixed or invalid");
        }
        collision = identity;
    }

    public void validateOriginal(TriangleMesh mesh) throws IOException {
        if (!NovalisMeshContacts.supports(mesh, new AABB(.2, 65, .2, .8, 66.8, .8))) {
            throw new IOException("Original Novalis ship arrival is not supported");
        }
    }

    public boolean plannedWater(BlockPos pos) {
        var column = new NovalisTerrainLayout.Column(pos.getY(), pos.getY() + 1, true);
        NovalisTerrainLayout.fillColumn(pos.getX(), pos.getZ(), column);
        return !column.states[0].getFluidState().isEmpty();
    }

    /** Recess contacts may use only the generated shape at the same coordinate. */
    public BlockState[] authoredColumn(int x, int z, int bottom, int top) {
        return column(bottom, top).fill(x, z);
    }

    public boolean usesOriginalCollision() {
        return collision.original();
    }

    /** Enables the crank footholds for subsequent generation only. */
    public void enableNativeCrankSills() {
        crankSills = !usesOriginalCollision();
    }

    @Override
    protected void generatedTerrain(ChunkAccess chunk) {
        if (collision.original() && NovalisCollisionStorage.owns(chunk.getPos())) {
            NovalisCollisionStorage.stamp(chunk, collision);
        }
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
        var column = new NovalisTerrainLayout.Column(bottom, top, collision.original());
        boolean fitted = crankSills;
        return (x, z) -> {
            NovalisTerrainLayout.fillColumn(x, z, column, fitted);
            return column.states;
        };
    }
}
