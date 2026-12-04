package com.github.giannigr.racmc.collision;

import net.minecraft.world.phys.Vec3;

/** Source-clock lateral intent and planar motion, independent of player animation. */
final class Rac1LedgeShimmy {
    static final double LOOK_AHEAD = .30;
    private static final double MIN_SIDE_ALIGNMENT = Math.sqrt(.5);
    private static final int CYCLE_STEPS = 24;
    private int side;
    private int key;

    /**
     * Minecraft's keys have full magnitude after opposing keys cancel. Resolve their world direction
     * from the view yaw, then compare it to the sides of the actual wall-facing grip.
     */
    Vec3 direction(Rac1LedgeHang.Controls controls, float viewYaw, Vec3 outward) {
        double yaw = Math.toRadians(viewYaw);
        var view = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        var forward = view.scale(axis(controls.forwardDown(), controls.backIntent()));
        var across = rightOf(view).scale(axis(controls.rightDown(), controls.leftDown()));
        var intent = forward.add(across);
        var right = rightOf(outward.reverse());
        double alignment = intent.normalize().dot(right);
        // Account for normalization roundoff at exactly 45 degrees.
        double magnitude = Math.abs(alignment);
        int next = alignment > 0 ? 1 : -1;
        boolean aligned = side == 0 ? magnitude > MIN_SIDE_ALIGNMENT + 1e-10
                : magnitude >= MIN_SIDE_ALIGNMENT - 1e-10 && next == side;
        if (intent.horizontalDistanceSqr() <= .25 || !aligned) {
            end();
            return Vec3.ZERO;
        }
        side = next;
        return right.scale(side);
    }

    Vec3 displacement(Vec3 from, Vec3 beside, double scale) {
        var midpoint = from.lerp(beside, .5).subtract(from);
        var planar = new Vec3(midpoint.x, 0, midpoint.z);
        double rate = sourceStepRate(key) * scale;
        key = (key + 1) % CYCLE_STEPS;
        return planar.normalize().scale(Math.copySign(Math.min(Math.abs(rate), planar.length()), rate));
    }

    void end() {
        side = 0;
        key = 0;
    }

    // Half-rate per 60 Hz update, from the pinned ReRAC ledge physics reading.
    // The full 24-sample window is used without tying movement to a rendered animation.
    private static double sourceStepRate(int key) {
        return switch (key) {
            case 2 -> .0125;
            case 3 -> .025;
            case 4 -> .0375;
            case 5, 6 -> .081;
            case 7 -> .0535;
            case 8, 9, 10 -> .0185;
            case 11, 12 -> -.0085;
            case 13, 14 -> -.0175;
            default -> 0;
        };
    }

    private static int axis(boolean positive, boolean negative) {
        return (positive ? 1 : 0) - (negative ? 1 : 0);
    }

    private static Vec3 rightOf(Vec3 heading) {
        return new Vec3(-heading.z, 0, heading.x);
    }
}
