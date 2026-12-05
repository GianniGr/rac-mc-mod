package com.github.giannigr.racmc.gameplay.race;

import net.minecraft.world.phys.Vec3;

/** One server collision-resolved movement piece; fractions are relative to its server tick. */
record RaceMotion(Vec3 from, Vec3 to, double startFraction, double endFraction) {
    RaceMotion {
        if (!RaceGate.finite(from) || !RaceGate.finite(to)
                || !Double.isFinite(startFraction) || !Double.isFinite(endFraction)
                || startFraction < 0 || endFraction > 1 || startFraction >= endFraction) {
            throw new IllegalArgumentException("Invalid race movement");
        }
    }

    static RaceMotion stopped(Vec3 position) {
        return new RaceMotion(position, position, 0, 1);
    }

    private Vec3 at(double fraction) {
        return from.lerp(to, (fraction - startFraction) / (endFraction - startFraction));
    }

    /** Contact in the same part of the tick, including riders passing entirely through each other. */
    boolean contacts(RaceMotion other, double width, double height) {
        double start = Math.max(startFraction, other.startFraction);
        double end = Math.min(endFraction, other.endFraction);
        if (start > end) return false;
        Vec3 separation = at(start).subtract(other.at(start));
        Vec3 relativeMotion = at(end).subtract(other.at(end)).subtract(separation);

        double horizontalSpeed = relativeMotion.horizontalDistanceSqr();
        double first = 0;
        double last = 1;
        if (relativeMotion.y != 0) {
            double below = (-height - separation.y) / relativeMotion.y;
            double above = (height - separation.y) / relativeMotion.y;
            first = Math.max(0, Math.min(below, above));
            last = Math.min(1, Math.max(below, above));
        } else if (Math.abs(separation.y) > height) {
            return false;
        }
        if (first > last) return false;
        double closest = horizontalSpeed == 0 ? first
                : Math.clamp(-(separation.x * relativeMotion.x + separation.z * relativeMotion.z)
                        / horizontalSpeed, first, last);
        return separation.add(relativeMotion.scale(closest)).horizontalDistanceSqr() <= width * width;
    }
}
