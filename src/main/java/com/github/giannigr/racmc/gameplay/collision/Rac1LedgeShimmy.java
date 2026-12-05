package com.github.giannigr.racmc.gameplay.collision;

import net.minecraft.world.phys.Vec3;

/** Source-clock lateral intent and planar motion, independent of player animation. */
final class Rac1LedgeShimmy {
    static final double LOOK_AHEAD = .30;
    private static final int CYCLE_STEPS = 24;
    private int side;
    private int key;

    /** Left and right belong to Ratchet's wall-facing grip; camera yaw is free while hanging. */
    Vec3 direction(Rac1LedgeHang.Controls controls, Vec3 outward) {
        int next = (controls.rightDown() ? 1 : 0) - (controls.leftDown() ? 1 : 0);
        if (next != side) {
            key = 0;
            side = next;
        }
        return next == 0 ? Vec3.ZERO : new Vec3(outward.z, 0, -outward.x).scale(next);
    }

    Vec3 displacement(Vec3 from, Vec3 beside, double scale) {
        var midpoint = from.lerp(beside, .5).subtract(from);
        var planar = new Vec3(midpoint.x, 0, midpoint.z);
        double rate = sourceStepRate(key) * scale;
        key = (key + 1) % CYCLE_STEPS;
        return planar.normalize().scale(Math.copySign(Math.min(Math.abs(rate), planar.length()), rate));
    }

    int key() {
        return key;
    }

    int sequence() {
        return side < 0 ? 0x24 : 0x25;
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

}
