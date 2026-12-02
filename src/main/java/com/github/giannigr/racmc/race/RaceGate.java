package com.github.giannigr.racmc.race;

import net.minecraft.world.phys.Vec3;

/** A finite vertical checkpoint plane in course coordinates. Forward points down the track. */
record RaceGate(Vec3 center, Vec3 forward, double halfWidth, double minY, double maxY) {
    RaceGate {
        if (!finite(center) || !finite(forward) || forward.y != 0 || forward.lengthSqr() < 1.0e-8
                || !Double.isFinite(halfWidth) || halfWidth <= 0
                || !Double.isFinite(minY) || !Double.isFinite(maxY) || minY >= maxY) {
            throw new IllegalArgumentException("Invalid race gate");
        }
        forward = forward.normalize();
    }

    record Crossing(double fraction, boolean forward) {}

    Crossing crossing(Vec3 from, Vec3 to) {
        double before = signedDistance(from);
        double after = signedDistance(to);
        // A sweep reaching the plane still belongs to the side it approached from.
        // Credit is granted when it leaves that side, once, on the next nonzero step.
        boolean downstream = before <= 0 && after > 0;
        if (!downstream && !(before >= 0 && after < 0)) return null;
        double fraction = before / (before - after);
        Vec3 point = from.lerp(to, fraction);
        double lateral = (point.z - center.z) * forward.x - (point.x - center.x) * forward.z;
        return Math.abs(lateral) <= halfWidth && point.y >= minY && point.y <= maxY
                ? new Crossing(fraction, downstream) : null;
    }

    double signedDistance(Vec3 point) {
        return (point.x - center.x) * forward.x + (point.z - center.z) * forward.z;
    }

    static boolean finite(Vec3 point) {
        return point != null && Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z);
    }
}
