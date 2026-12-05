package com.github.giannigr.racmc.gameplay.swingshot;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftDistrict;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;

/** Every native ray or swept-body check is fenced to an already-loaded envelope. */
final class SwingshotSpace {
    private static final double MAX_RAY_SQUARED = 32 * 32;

    private SwingshotSpace() {}

    static Vec3 lineOrigin(ServerPlayer player) {
        return player.position().add(0, .5, 0);
    }

    static Vec3 handOrigin(ServerPlayer player, InteractionHand hand) {
        HumanoidArm arm = hand == InteractionHand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
        double yaw = Math.toRadians(player.getYRot());
        double side = arm == HumanoidArm.RIGHT ? .27 : -.27;
        return player.getEyePosition().add(-.32 * Math.sin(yaw) - side * Math.cos(yaw), -.47,
                .32 * Math.cos(yaw) - side * Math.sin(yaw));
    }

    static boolean clear(ServerPlayer player, Vec3 from, Vec3 to) {
        if (!SwingshotFrame.validPoint(from) || !SwingshotFrame.validPoint(to)
                || from.distanceToSqr(to) > MAX_RAY_SQUARED) return false;
        var level = player.serverLevel();
        if (!loaded(level, new AABB(from, to))) return false;
        var context = new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player);
        if (RilgarLiftDistrict.carries(player)) {
            return TriangleRays.clipAccepted(level, context).filter(TriangleRays::misses).isPresent();
        }
        return TriangleRays.misses(TriangleRays.clip(level, context));
    }

    static boolean swept(ServerPlayer player, Vec3 displacement) {
        var box = player.getBoundingBox();
        // Native collision may try the player's step-up height as well as the direct displacement.
        return loaded(player.serverLevel(), box.expandTowards(displacement).expandTowards(0, player.maxUpStep(), 0));
    }

    static boolean airborneAbove(ServerPlayer player, double height) {
        var box = player.getBoundingBox();
        AABB below = box.expandTowards(0, -height, 0);
        return loaded(player.serverLevel(), below)
                && (RilgarLiftDistrict.carries(player) ? aboveAcceptedTerrain(player.level(), box, height)
                        : LevelTriangleMeshes.get(player.level())
                                .filter(mesh -> TriangleMovement.supported(mesh, box, height)).isEmpty())
                && Shapes.collide(Direction.Axis.Y, box, player.level().getBlockCollisions(player, below), -height)
                    == -height;
    }

    static boolean aboveAcceptedTerrain(Level level, AABB body, double height) {
        var view = MovingTriangleViews.movement(level, body.expandTowards(0, -height, 0));
        return view.ready() && (view.mesh() == null || !TriangleMovement.supported(view.mesh(), body, height));
    }

    private static boolean loaded(ServerLevel level, AABB area) {
        if (area.minY < level.getMinBuildHeight() || area.maxY > level.getMaxBuildHeight()
                || !level.getWorldBorder().isWithinBounds(area)) return false;
        // Native collision and context-dependent block shapes can inspect adjacent blocks.
        AABB halo = area.inflate(1);
        BlockPos first = BlockPos.containing(halo.minX, halo.minY, halo.minZ);
        BlockPos last = BlockPos.containing(halo.maxX, halo.maxY, halo.maxZ);
        for (int x = SectionPos.blockToSectionCoord(first.getX()); x <= SectionPos.blockToSectionCoord(last.getX()); x++) {
            for (int z = SectionPos.blockToSectionCoord(first.getZ()); z <= SectionPos.blockToSectionCoord(last.getZ()); z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) return false;
            }
        }
        return true;
    }
}
