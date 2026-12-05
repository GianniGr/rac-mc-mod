package com.github.giannigr.racmc.presentation.client.swingshot;

import net.minecraft.util.Mth;

/** Class 803 faces the player in the source XY plane; +X is its forward axis. */
public final class SwingshotTargetFacing {
    private static final float ACCELERATION = .1f; // 360 degrees * (1/60 s)^2
    private static final float MAX_SPEED = 12f; // 720 degrees/s * (1/60 s)
    private float angle, previous, velocity;
    private long updated = Long.MIN_VALUE;

    public SwingshotTargetFacing(float initialYaw) {
        angle = initialYaw;
        previous = initialYaw;
    }

    public float yaw(double sourceX, double sourceY, long tick, float partial) {
        if (tick != updated) {
            long lastTick = updated;
            updated = tick;
            previous = angle;
            if (tick <= lastTick || sourceX * sourceX + sourceY * sourceY < 1e-12) {
                velocity = 0;
            } else {
                if (lastTick != tick - 1) velocity = 0;
                float target = (float) Math.toDegrees(Math.atan2(sourceY, sourceX));
                // Advance the nominal three retail updates per Minecraft tick. Multiple
                // render passes and frames inside the same game tick share those updates.
                for (int step = 0; step < 3; step++) {
                    turn(target);
                }
            }
        }
        return Mth.rotLerp(partial, previous, angle);
    }

    private void turn(float target) {
        float remaining = Mth.wrapDegrees(target - angle);
        float desired = Math.copySign(Math.min(MAX_SPEED,
                (float) Math.sqrt(2 * ACCELERATION * Math.abs(remaining))), remaining);
        velocity += Math.clamp(desired - velocity, -ACCELERATION, ACCELERATION);
        if (Math.signum(remaining) == Math.signum(velocity) && Math.abs(remaining) <= Math.abs(velocity)) {
            angle = target;
            velocity = 0;
        } else {
            angle = Mth.wrapDegrees(angle + velocity);
        }
    }
}
