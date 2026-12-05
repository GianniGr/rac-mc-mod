package com.github.giannigr.racmc.gameplay.crank;

import net.minecraft.world.phys.Vec3;

final class CrankControl {
    static final double MAX_SPEED = 3.7 * .75;
    static final double ACCELERATION = 5.5 * .75 / 20;
    static final int WIND_DOWN_TICKS = 20;
    static final int LATCH_TICKS = 17;
    static final int ORDINARY_RELEASE_TICKS = 20;
    static final int IDLE_TICKS = 10;

    private CrankControl() {}

    static Vec3 direction(CrankRequest request) {
        double yaw = Math.toRadians(request.cameraYaw());
        double side = request.side(), forward = request.forward();
        double divisor = Math.max(1, Math.hypot(side, forward));
        return new Vec3((side * Math.cos(yaw) - forward * Math.sin(yaw)) / divisor, 0,
                (side * Math.sin(yaw) + forward * Math.cos(yaw)) / divisor);
    }

    static Step turn(CrankPlacement placement, double progress, double angle, double speed, Vec3 direction) {
        double along = direction.dot(placement.tangent(angle));
        double desired = along > 1e-6 ? along * MAX_SPEED : 0;
        double nextSpeed = speed + Math.clamp(desired - speed, -ACCELERATION, ACCELERATION);
        double totalAngle = placement.turns() * Math.TAU;
        double remaining = (1 - progress) * totalAngle;
        double delta = Math.min(nextSpeed / 20 / placement.radius(), remaining);
        return new Step(delta == remaining ? 1 : progress + delta / totalAngle,
                Math.IEEEremainder(angle + delta, Math.TAU),
                delta * 20 * placement.radius());
    }

    record Step(double progress, double angle, double speed) {}
}
