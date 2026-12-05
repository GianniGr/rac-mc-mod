package com.github.giannigr.racmc.gameplay.race;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** A finite vertical checkpoint plane in course coordinates. Forward points down the track. */
record RaceGate(Vec3 center, Vec3 forward, Opening road,
                @Nullable Opening alternate) {
    /** Lateral offsets are signed, positive to the rider's left. Heights are world Y. */
    record Opening(double minLateral, double maxLateral, double minY, double maxY) {
        Opening {
            if (!Double.isFinite(minLateral) || !Double.isFinite(maxLateral) || minLateral >= maxLateral
                    || !Double.isFinite(minY) || !Double.isFinite(maxY) || minY >= maxY) {
                throw new IllegalArgumentException("Invalid race gate opening");
            }
        }

        boolean intersects(double lateral, double reach, double y) {
            return lateral + reach >= minLateral && lateral - reach <= maxLateral && y >= minY && y <= maxY;
        }
    }

    RaceGate(Vec3 center, Vec3 forward, double halfWidth, double minY, double maxY) {
        this(center, forward, new Opening(-halfWidth, halfWidth, minY, maxY), null);
    }

    RaceGate {
        if (!finite(center) || !finite(forward) || forward.y != 0 || forward.lengthSqr() < 1.0e-8 || road == null) {
            throw new IllegalArgumentException("Invalid race gate");
        }
        forward = forward.normalize();
    }

    boolean withinBounds(Vec3 point) {
        return withinBounds(point, 0);
    }

    boolean withinBounds(Vec3 point, double halfWidth) {
        double lateral = (point.x - center.x) * forward.z - (point.z - center.z) * forward.x;
        double reach = halfWidth * (Math.abs(forward.x) + Math.abs(forward.z));
        return road.intersects(lateral, reach, point.y)
                || (alternate != null && alternate.intersects(lateral, reach, point.y));
    }

    double signedDistance(Vec3 point) {
        return (point.x - center.x) * forward.x + (point.z - center.z) * forward.z;
    }

    static boolean finite(Vec3 point) {
        return point != null && Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z);
    }
}
