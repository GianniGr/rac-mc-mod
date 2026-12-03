package com.github.giannigr.racmc.aridia;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.collision.OriginalCollisionGenerator;
import com.github.giannigr.racmc.collision.OriginalCollisionProfile;
import com.github.giannigr.racmc.collision.TriangleMesh;
import com.github.giannigr.racmc.collision.TriangleMovement;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionIdentity;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionStorage;
import com.github.giannigr.racmc.novalis.platform.NovalisPlatforms;
import com.github.giannigr.racmc.swingshot.SwingshotTarget;
import com.github.giannigr.racmc.swingshot.SwingshotTargets;
import com.github.giannigr.racmc.world.NativeTerrainGenerator;
import com.mojang.serialization.MapCodec;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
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

/** Original-only L02 generator. Its sole owned block is the independent return marker. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class AridiaTerrainGenerator extends NativeTerrainGenerator
        implements OriginalCollisionGenerator, SwingshotTargets.AuthoredProvider {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "aridia_terrain");
    private static final MapCodec<AridiaTerrainGenerator> CODEC =
            Biome.CODEC.fieldOf("biome").xmap(AridiaTerrainGenerator::new, generator -> generator.biome).stable();
    private volatile Activation activation;
    private TriangleMesh quicksand;

    private record Activation(OriginalCollisionProfile profile, NovalisCollisionIdentity identity) {}

    private AridiaTerrainGenerator(Holder<Biome> biome) {
        super(biome, 16, 144);
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.CHUNK_GENERATOR, ID, () -> CODEC);
    }

    @Override protected MapCodec<? extends ChunkGenerator> codec() { return CODEC; }

    @Override
    protected boolean containsChunk(ChunkPos pos) {
        return activation != null && pos.equals(new ChunkPos(AridiaLevel.DEPARTURE_MARKER));
    }

    @Override
    protected Column column(int bottom, int top) {
        var empty = new BlockState[top - bottom];
        Arrays.fill(empty, Blocks.AIR.defaultBlockState());
        var marker = AridiaLevel.DEPARTURE_MARKER;
        if (activation == null || marker.getY() < bottom || marker.getY() >= top) return (x, z) -> empty;
        var placed = empty.clone();
        placed[marker.getY() - bottom] = Blocks.CHISELED_STONE_BRICKS.defaultBlockState();
        return (x, z) -> x == marker.getX() && z == marker.getZ() ? placed : empty;
    }

    @Override
    protected void generatedTerrain(ChunkAccess chunk) {
        var current = activation;
        if (current != null) NovalisCollisionStorage.stamp(current.profile(), chunk, current.identity());
    }

    @Override
    public void validateOriginal(OriginalCollisionProfile profile, Rac1StaticCollision.Result collision) throws IOException {
        if (!AridiaLevel.KEY.equals(profile.level()) || !TriangleMovement.supported(collision.mesh(), AridiaLevel.arrivalBody())
                || collision.mesh().overlaps(AridiaLevel.arrivalBody())
                || collision.mesh().overlaps(new AABB(AridiaLevel.DEPARTURE_MARKER))
                || !collision.waterFaces().isEmpty() || collision.contactFaces().size() != 1026) {
            throw new IOException("Original Aridia landing, marker or quicksand does not match the terrain");
        }
        NovalisPlatforms.validateOriginal(collision.mesh(), AridiaLiftRoutes.ALL);
        quicksand = new TriangleMesh(collision.contactFaces().stream().map(Rac1StaticCollision.ContactFace::triangle)
                .toList());
    }

    @Override
    public void enableOriginal(OriginalCollisionProfile profile, NovalisCollisionIdentity identity) {
        if (profile != AridiaLevel.ORIGINAL_COLLISION || activation != null || quicksand == null
                || !identity.original()) {
            throw new IllegalStateException("Aridia terrain activation is invalid or already locked");
        }
        activation = new Activation(profile, identity);
    }

    TriangleMesh quicksand() {
        return activation == null ? null : quicksand;
    }

    @Override
    public List<SwingshotTarget> authoredSwingshotTargets() {
        return activation == null ? List.of() : AridiaVersaTargets.ALL;
    }
}
