package com.github.giannigr.racmc.levels.rac1.kerwan;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.gameplay.collision.OriginalCollisionGenerator;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.content.item.RacMcEntities;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionStorage;
import com.github.giannigr.racmc.gameplay.worldgen.terrain.NativeTerrainGenerator;
import com.mojang.serialization.MapCodec;
import java.io.IOException;
import net.minecraft.core.Holder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class KerwanTerrainGenerator extends NativeTerrainGenerator implements OriginalCollisionGenerator {
    private static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "kerwan_terrain");
    private static final MapCodec<KerwanTerrainGenerator> CODEC =
            Biome.CODEC.fieldOf("biome").xmap(KerwanTerrainGenerator::new, generator -> generator.biome).stable();
    private record Admission(OriginalCollisionProfile profile, NovalisCollisionIdentity identity) {}

    private volatile Admission admission;
    private Vec3 helgaFeet;

    private KerwanTerrainGenerator(Holder<Biome> biome) {
        super(biome, 16, 144);
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.CHUNK_GENERATOR, ID, () -> CODEC);
    }

    @Override
    public void validateOriginal(OriginalCollisionProfile profile, Rac1StaticCollision.Result original) throws IOException {
        var mesh = original.mesh();
        var standing = new AABB(-.3, 0, -.3, .3, 1.8, .3);
        var arrival = standing.move(KerwanLevel.ARRIVAL);
        var departure = standing.move(KerwanLevel.DEPARTURE);
        if (mesh.overlaps(arrival) || !TriangleMovement.supported(mesh, arrival) || mesh.overlaps(departure)
                || !TriangleMovement.supported(mesh, departure)) {
            throw new IOException("Original Kerwan arrival or return marker lacks clearance or footing");
        }
        // The source placement is slightly above the quantized pavement. Fit the full native
        // actor body to that pavement, just as a player would settle onto it.
        var start = KerwanLevel.HELGA_PLACEMENT.add(0, .25, 0);
        var body = RacMcEntities.HELGA.get().getDimensions().makeBoundingBox(start);
        var fall = new Vec3(0, -.5, 0);
        var floor = mesh.sweep(body, fall).contact().filter(hit -> hit.normal().y > .7);
        if (floor.isEmpty() || mesh.overlaps(body.move(fall.scale(floor.get().fraction())))) {
            throw new IOException("Original Kerwan Helga placement lacks clearance or footing");
        }
        helgaFeet = start.add(fall.scale(floor.get().fraction()));
    }

    @Override
    public void enableOriginal(OriginalCollisionProfile profile, NovalisCollisionIdentity identity) {
        if ((profile != KerwanLevel.ORIGINAL_COLLISION && profile != KerwanLevel.BAKED_COLLISION)
                || admission != null || profile.version() != identity.profile()
                || helgaFeet == null) {
            throw new IllegalStateException("Kerwan generation mode is already fixed or invalid");
        }
        admission = new Admission(profile, identity);
    }

    @Override
    protected void generatedTerrain(ChunkAccess chunk) {
        var original = admission;
        if (original != null) NovalisCollisionStorage.stamp(original.profile(), chunk, original.identity());
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion region) {
        if (admission == null || !region.getCenter().equals(new ChunkPos(BlockPos.containing(helgaFeet)))) return;
        var helga = RacMcEntities.HELGA.get().create(region.getLevel());
        if (helga == null) throw new IllegalStateException("Could not create the Kerwan Helga placement");
        helga.moveTo(helgaFeet.x, helgaFeet.y, helgaFeet.z, KerwanLevel.HELGA_YAW, 0);
        region.addFreshEntity(helga);
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    protected boolean containsChunk(ChunkPos pos) {
        var bounds = KerwanLevel.nativeArtBounds();
        return bounds.intersects(pos.getMinBlockX(), pos.getMinBlockZ(), pos.getMaxBlockX(), pos.getMaxBlockZ());
    }

    @Override
    protected Column column(int bottom, int top) {
        var column = new KerwanTerrainLayout.Column(bottom, top);
        return admission != null ? column::fillOriginal : column::fill;
    }
}
