package com.github.giannigr.racmc.gameplay.weapons.bomb;

import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import net.minecraft.util.Mth;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

final class BombBallistics {
    static final int FLIGHT_TICKS = 100;
    static final int DEEP_WATER_TICKS = 7;
    static final int WAVE_STEPS = 5;
    static final double GRAVITY = 11.0 / 400;
    static final double WATER_GRAVITY = 1.1 / 400;
    static final Vec3 SINK = new Vec3(0, -1.5 / 20, 0);
    private static final double SPEED = 8.5 / 20;
    private static final double GOLD_AIM_REACH = 8.5 + 2.5;

    private BombBallistics() {}

    static Vec3 launch(float yaw, float pitch) {
        double radians = Math.toRadians(Mth.clamp(pitch, -80, 34));
        double up = Mth.clamp(.16 - Math.sin(radians) * .31, -.275, .275);
        return Vec3.directionFromRotation(0, yaw).scale(SPEED).add(0, up, 0);
    }

    /** Native mouse-look is the aimed throw: use the Gold reach without increasing horizontal speed. */
    static Vec3 goldLaunch(ServerPlayer owner, Vec3 palm) {
        Vec3 forward = Vec3.directionFromRotation(0, owner.getYRot());
        double slope = -Math.tan(Math.toRadians(Mth.clamp(owner.getXRot(), -80, 34)));
        double range = GOLD_AIM_REACH * (1 - slope);
        Vec3 target = palm.add(forward.scale(GOLD_AIM_REACH));
        if (range > 0) {
            Vec3 eye = owner.getEyePosition();
            Vec3 offset = forward.add(0, slope, 0).scale(range);
            Vec3 end = eye.add(offset);
            var bounds = new AABB(eye, end);
            var level = owner.serverLevel();
            if (level.hasChunksAt(BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ),
                    BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ))) {
                var hit = TriangleRays.clip(level, new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
                target = hit.getType() == HitResult.Type.MISS ? eye.add(offset.scale(5)) : hit.getLocation();
            }
        }
        Vec3 relative = target.subtract(palm);
        if (relative.lengthSqr() > GOLD_AIM_REACH * GOLD_AIM_REACH)
            relative = relative.normalize().scale(GOLD_AIM_REACH - .01);
        Vec3 heading = relative.multiply(1, 0, 1).normalize();
        if (relative.horizontalDistance() < 1.5 || forward.dot(heading) < Math.cos(Math.toRadians(50))) {
            relative = forward.scale(1.5);
            heading = forward;
        }
        double flight = relative.horizontalDistance() / SPEED;
        double up = relative.y / flight + GRAVITY * flight / 2;
        return heading.scale(SPEED).add(0, Math.min(up, GRAVITY * GOLD_AIM_REACH / SPEED / 2), 0);
    }

    static double radius(int step) {
        return .5 + 2.0 * Mth.clamp(step, 0, WAVE_STEPS) / WAVE_STEPS;
    }

    static double radius(int step, boolean gold) {
        if (!gold) return radius(step);
        // The impact query covers 2 * .5 immediately; the timed query grows from .5 to 2 * 3 - .5.
        return Math.max(1, .5 + 5.0 * Mth.clamp(step, 0, WAVE_STEPS) / WAVE_STEPS);
    }
}
