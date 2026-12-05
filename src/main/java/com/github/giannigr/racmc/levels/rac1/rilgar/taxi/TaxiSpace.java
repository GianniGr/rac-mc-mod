package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.gameplay.travel.ArrivalOccupancy;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarLiquid;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarTerrain;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Loaded-only clearance for the taxi hull and passenger. */
final class TaxiSpace {
    static final double SEAT_HEIGHT = .58;
    private static final double EPSILON = 1E-6;
    // Narrow prow and tail, a central cabin/deck, and the two lower wheel/engine pods.
    // Local X is forward, Y up. Test each piece separately around bends and dock lips.
    private static final List<AABB> HULL = List.of(
            new AABB(-1.75, -.61, -.70, .92, .57, .70),
            new AABB(-2.61, -.28, -.41, -1.75, .41, .41),
            new AABB(.92, -.52, -.65, 1.67, .28, .65),
            new AABB(-.64, -1.22, -.98, .91, -.32, -.38),
            new AABB(-.64, -1.22, .38, .91, -.32, .98),
            new AABB(-.50, -.40, -1.26, .85, .22, -.70),
            new AABB(-.50, -.40, .70, .85, .22, 1.26));

    private TaxiSpace() {}

    static AABB standing(ServerPlayer player, Vec3 feet) {
        return player.getDimensions(Pose.STANDING).makeBoundingBox(feet);
    }

    static Vec3 seat(Vec3 pivot) { return pivot.add(0, SEAT_HEIGHT, 0); }

    static @Nullable Vec3 fitPad(ServerLevel level, Vec3 anchor) {
        var mesh = RilgarTerrain.mesh(level);
        return mesh == null ? anchor : RilgarTerrain.fitFeet(mesh, anchor,
                EntityType.PLAYER.getDimensions().makeBoundingBox(anchor), .5);
    }

    static boolean ready(ServerLevel level, AABB area) {
        return ready(level, NovalisTerrainSupport.requiredChunks(area))
                && area.minY >= level.getMinBuildHeight() && area.maxY <= level.getMaxBuildHeight()
                && level.getWorldBorder().isWithinBounds(area);
    }

    static boolean ready(ServerLevel level, Collection<ChunkPos> chunks) {
        return !chunks.isEmpty() && chunks.stream().allMatch(pos -> {
            var chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
            return chunk != null && chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL)
                    && level.areEntitiesLoaded(pos.toLong());
        });
    }

    static boolean padPresent(ServerLevel level, @Nullable Vec3 pad) {
        if (pad == null) return false;
        var sole = AABB.ofSize(pad.add(0, -.02, 0), .22, .04, .22);
        if (!ready(level, sole)) return false;
        var mesh = RilgarTerrain.mesh(level);
        if (mesh == null) return level.getBlockCollisions(null, sole).iterator().hasNext();
        return TriangleMovement.supported(mesh, EntityType.PLAYER.getDimensions().makeBoundingBox(pad), .001);
    }

    static boolean safeStand(ServerLevel level, ServerPlayer player, Vec3 feet) {
        AABB body = standing(player, feet);
        return ready(level, body) && NovalisTerrainSupport.hasSafeSupport(level, player, body)
                && RilgarLiquid.depth(level, body) == 0
                && ArrivalOccupancy.clear(level, player, body) && noBodies(level, player, body, body::intersects);
    }

    static boolean canReach(ServerLevel level, ServerPlayer player, RilgarTaxiEntity taxi) {
        var eye = player.getEyePosition();
        return player.canInteractWithEntity(taxi, 0)
                && visible(level, player, eye, taxi.position().add(0, .35, 0))
                && visible(level, player, eye, seat(taxi.position()));
    }

    private static boolean visible(ServerLevel level, ServerPlayer player, Vec3 from, Vec3 to) {
        return ready(level, new AABB(from, to).inflate(.01)) && TriangleRays.misses(TriangleRays.clip(level,
                new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)));
    }

    static boolean clearStep(ServerLevel level, RilgarTaxiEntity taxi, ServerPlayer rider,
                             TaxiRoute.Pose from, TaxiRoute.Pose to) {
        AABB body = standing(rider, seat(from.pivot())).minmax(standing(rider, seat(to.pivot())));
        var mesh = RilgarTerrain.mesh(level);
        if (!ready(level, body) || !level.noBlockCollision(taxi, body)
                || (mesh != null && mesh.overlaps(body))
                || RilgarLiquid.depth(level, body) > 0
                || !ArrivalOccupancy.clear(level, rider, body)
                || !noBodies(level, rider, body, body::intersects)
                || BlockPos.betweenClosedStream(body.deflate(EPSILON)).anyMatch(pos ->
                    EntityType.PLAYER.isBlockDangerous(level.getBlockState(pos))
                    || !level.getFluidState(pos).isEmpty())) return false;
        for (AABB piece : HULL) {
            if (!clearHull(level, taxi, rider, mesh, swept(piece, from, to))) return false;
        }
        return true;
    }

    static boolean hullClear(TriangleMesh mesh, TaxiRoute.Pose from, TaxiRoute.Pose to) {
        return HULL.stream().map(piece -> swept(piece, from, to)).noneMatch(hull -> hull.crosses(mesh));
    }

    private static Hull swept(AABB piece, TaxiRoute.Pose from, TaxiRoute.Pose to) {
        var forward = Vec3.directionFromRotation(0, Mth.rotLerp(.5F, from.yaw(), to.yaw()));
        var side = new Vec3(-forward.z, 0, forward.x);
        var move = to.pivot().subtract(from.pivot());
        var local = piece.getCenter();
        var center = from.pivot().add(move.scale(.5)).add(forward.scale(local.x))
                .add(side.scale(local.z)).add(0, local.y, 0);
        // Enclose the substep at its midpoint orientation, including the furthest rotating corner.
        var radius = Math.hypot(Math.max(Math.abs(piece.minX), Math.abs(piece.maxX)),
                Math.max(Math.abs(piece.minZ), Math.abs(piece.maxZ)));
        double turn = Math.toRadians(Math.abs(Mth.wrapDegrees(to.yaw() - from.yaw())));
        double margin = 2 * radius * Math.sin(turn / 4);
        return new Hull(center, forward, side, (piece.getXsize() + Math.abs(move.dot(forward))) / 2 + margin,
                (piece.getYsize() + Math.abs(move.y)) / 2,
                (piece.getZsize() + Math.abs(move.dot(side))) / 2 + margin);
    }

    private record Hull(Vec3 center, Vec3 forward, Vec3 side, double length, double height, double width) {
        AABB bounds() {
            double x = Math.abs(forward.x) * length + Math.abs(side.x) * width;
            double z = Math.abs(forward.z) * length + Math.abs(side.z) * width;
            return AABB.ofSize(center, 2 * x, 2 * height, 2 * z);
        }

        boolean overlaps(AABB shape) {
            if (!bounds().intersects(shape)) return false;
            // Blocks and occupants are world-axis aligned. Test the two remaining separating axes.
            var delta = shape.getCenter().subtract(center);
            return overlapsAxis(shape, delta, forward, length) && overlapsAxis(shape, delta, side, width);
        }

        boolean crosses(TriangleMesh mesh) {
            return mesh.overlaps(bounds());
        }

        private static boolean overlapsAxis(AABB shape, Vec3 delta, Vec3 axis, double extent) {
            double projected = (Math.abs(axis.x) * shape.getXsize() + Math.abs(axis.z) * shape.getZsize()) / 2;
            return Math.abs(delta.dot(axis)) < extent + projected - EPSILON;
        }
    }

    private static boolean clearHull(ServerLevel level, RilgarTaxiEntity taxi, ServerPlayer player,
                                     TriangleMesh mesh, Hull hull) {
        AABB area = hull.bounds();
        if (!ready(level, area) || (mesh != null && hull.crosses(mesh)) || RilgarLiquid.depth(level, area) > 0) return false;
        for (var shape : level.getBlockCollisions(taxi, area)) {
            for (AABB box : shape.toAabbs()) {
                if (hull.overlaps(box)) return false;
            }
        }
        return noBodies(level, player, area, hull::overlaps)
                && level.players().stream().noneMatch(other -> other != player && other.isAlive()
                    && !other.isRemoved() && !other.isSpectator() && hull.overlaps(other.getBoundingBox()))
                && BlockPos.betweenClosedStream(area.deflate(EPSILON)).noneMatch(pos ->
                    !level.getFluidState(pos).isEmpty() && hull.overlaps(new AABB(pos)));
    }

    private static boolean noBodies(ServerLevel level, ServerPlayer player, AABB area, Predicate<AABB> intersects) {
        return level.getEntities(player, area, entity -> !(entity instanceof RilgarTaxiEntity)
                && !entity.isSpectator() && !entity.isRemoved()
                && (entity instanceof LivingEntity living && living.isAlive() || entity.canBeCollidedWith())
                && intersects.test(entity.getBoundingBox()))
                .isEmpty();
    }
}
