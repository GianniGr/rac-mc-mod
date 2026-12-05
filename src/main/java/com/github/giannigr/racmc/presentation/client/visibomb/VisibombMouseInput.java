package com.github.giannigr.racmc.presentation.client.visibomb;

import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombMotion;
import net.minecraft.util.Mth;

/** Accumulates processed mouse motion for one client tick, owned by a single camera lease. */
final class VisibombMouseInput {
    private static final double TURN_SCALE = .15F * VisibombMotion.ANGLE_UNITS_PER_DEGREE; // Entity.turn
    private double yaw;
    private double pitch;

    record Sample(int yaw, int pitch) {}

    void add(double turnX, double turnY) {
        if (Double.isFinite(turnX)) yaw += turnX * TURN_SCALE;
        if (Double.isFinite(turnY)) pitch += turnY * TURN_SCALE;
    }

    Sample drain() {
        int yawUnits = quantize(yaw);
        int pitchUnits = quantize(pitch);
        // Keep only sub-unit motion. Saturated motion must not steer any future tick.
        yaw = remainder(yaw, yawUnits);
        pitch = remainder(pitch, pitchUnits);
        return new Sample(yawUnits, pitchUnits);
    }

    private static int quantize(double units) {
        int limit = VisibombMotion.MAX_STEER_UNITS;
        return (int) Math.round(Mth.clamp(units, -limit, limit));
    }

    private static double remainder(double units, int sent) {
        return Math.abs(units) > VisibombMotion.MAX_STEER_UNITS ? 0 : units - sent;
    }
}
