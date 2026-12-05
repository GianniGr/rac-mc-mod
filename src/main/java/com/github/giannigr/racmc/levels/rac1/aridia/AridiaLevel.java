package com.github.giannigr.racmc.levels.rac1.aridia;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CollisionProfile;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile.Footprint;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import java.util.ArrayList;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Level 02 coordinate system and the independent post-landing and departure sites. */
public final class AridiaLevel {
    public static final ResourceKey<Level> KEY =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("racmc", "aridia"));
    public static final int SOURCE_LEVEL_ID = 2;
    public static final Vec3 ENTRY = new Vec3(0.5, 65, 0.5);
    public static final float ENTRY_YAW = Mth.wrapDegrees((float) (-90 - Math.toDegrees(2.31)));
    public static final BlockPos DEPARTURE_MARKER = new BlockPos(-5, 66, 7);
    public static final Vec3 SOURCE_ORIGIN = new Vec3(210.41, 170.35, 25.44072);
    private static final Rac1CollisionProfile.Transform TRANSFORM =
            new Rac1CollisionProfile.Transform(SOURCE_ORIGIN, ENTRY, 1, 0);
    public static final Rac1CollisionProfile COLLISION =
            new Rac1CollisionProfile(TRANSFORM, Set.of(2, 8, 9, 10, 12, 31), true, Set.of(3));
    public static final OriginalCollisionProfile ORIGINAL_COLLISION = new OriginalCollisionProfile(KEY, 1,
            new Footprint(-11, 7, -11, 7, 16, 144),
            Set.of("0ed2cdb5b0136ad73891762b3e6a738fe550c4aa2a876e79e9c7670525c6e405"),
            lease -> {
                var baked = Rac1StaticCollision.load(lease, SOURCE_LEVEL_ID, COLLISION);
                var supports = AridiaConveyors.supportFaces();
                var surfaces = new ArrayList<>(baked.solidSurfaceTypes());
                for (int i = 0; i < supports.size(); i++) surfaces.add(31);
                // The digest identifies the verified baked data; the profile version owns the belt caps.
                return new Rac1StaticCollision.Result(baked.mesh().withAdditionalTriangles(supports), surfaces,
                        baked.waterFaces(), baked.contactFaces(), baked.solidBounds(), baked.geometrySha256(),
                        baked.census(), baked.bakedSolidCount(), baked.blocksPerSourceUnit());
            });
    public static final double DEATH_Y = 65 - SOURCE_ORIGIN.z;

    private AridiaLevel() {}

    public static Vec3 sourceToWorld(double x, double y, double z) {
        return TRANSFORM.sourceToWorld(x, y, z);
    }

    public static Vec3 sourceToWorldDirection(double x, double y, double z) {
        return TRANSFORM.sourceToWorldDirection(x, y, z);
    }

    public static boolean isDeparture(BlockPos pos, BlockState state) {
        return DEPARTURE_MARKER.equals(pos) && state.is(Blocks.CHISELED_STONE_BRICKS);
    }

    public static AABB arrivalBody() {
        return EntityType.PLAYER.getDimensions().makeBoundingBox(ENTRY);
    }

    /** Prepare and commit both call this on the owning thread, with no chunk loads. */
    public static boolean canArriveLoaded(ServerLevel level, Entity visitor) {
        return canStandLoaded(level, visitor, visitor.getDimensions(Pose.STANDING).makeBoundingBox(ENTRY));
    }

    /** Dry static foothold for arrival or reconnect; a missing mesh never admits the visit. */
    public static boolean canStandLoaded(ServerLevel level, Entity visitor, AABB body) {
        if (!KEY.equals(level.dimension()) || !level.getServer().isSameThread()) return false;
        var mesh = LevelTriangleMeshes.get(level).orElse(null);
        return mesh != null && TriangleMovement.supported(mesh, body)
                && NovalisTerrainSupport.hasSafeSupport(level, visitor, body)
                && NovalisTerrainSupport.requiredChunks(body).stream().allMatch(pos -> level.areEntitiesLoaded(pos.toLong()))
                && level.getEntities(visitor, body, entity -> !entity.isSpectator() && !entity.isRemoved()).isEmpty();
    }
}
