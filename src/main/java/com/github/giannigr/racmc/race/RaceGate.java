package com.github.giannigr.racmc.race;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** A finite vertical checkpoint plane in course coordinates. Forward points down the track. */
record RaceGate(Vec3 center, Vec3 forward, double halfWidth, double minY, double maxY,
                @Nullable UpperOpening upperOpening) {
    record UpperOpening(double halfWidth, double maxY) {}

    RaceGate(Vec3 center, Vec3 forward, double halfWidth, double minY, double maxY) {
        this(center, forward, halfWidth, minY, maxY, null);
    }

    RaceGate {
        if (!finite(center) || !finite(forward) || forward.y != 0 || forward.lengthSqr() < 1.0e-8
                || !Double.isFinite(halfWidth) || halfWidth <= 0
                || !Double.isFinite(minY) || !Double.isFinite(maxY) || minY >= maxY) {
            throw new IllegalArgumentException("Invalid race gate");
        }
        if (upperOpening != null && (!Double.isFinite(upperOpening.halfWidth) || upperOpening.halfWidth <= 0
                || upperOpening.halfWidth > halfWidth || !Double.isFinite(upperOpening.maxY)
                || upperOpening.maxY <= maxY)) {
            throw new IllegalArgumentException("Invalid upper race gate opening");
        }
        forward = forward.normalize();
    }

    boolean withinBounds(Vec3 point) {
        double lateral = Math.abs((point.z - center.z) * forward.x - (point.x - center.x) * forward.z);
        if (point.y <= maxY) return lateral <= halfWidth && point.y >= minY;
        return upperOpening != null && lateral <= upperOpening.halfWidth && point.y <= upperOpening.maxY;
    }

    double signedDistance(Vec3 point) {
        return (point.x - center.x) * forward.x + (point.z - center.z) * forward.z;
    }

    static boolean finite(Vec3 point) {
        return point != null && Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z);
    }
}
