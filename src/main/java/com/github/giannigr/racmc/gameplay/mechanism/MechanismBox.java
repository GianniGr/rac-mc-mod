package com.github.giannigr.racmc.gameplay.mechanism;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** One solid, oriented piece. The three axes are orthonormal. */
public record MechanismBox(Vec3 center, Vec3 axisX, Vec3 axisY, Vec3 axisZ, Vec3 halfSize) {
    private static final Vec3 WORLD_X = new Vec3(1, 0, 0);
    private static final Vec3 WORLD_Y = new Vec3(0, 1, 0);
    private static final Vec3 WORLD_Z = new Vec3(0, 0, 1);
    private static final double EPSILON = 1e-8;

    public AABB bounds() {
        return new AABB(center, center).inflate(radius(WORLD_X), radius(WORLD_Y), radius(WORLD_Z));
    }

    public boolean overlaps(AABB body) {
        return sweep(body, Vec3.ZERO) < 1;
    }

    /**
     * A returning player can start inside a piece which moved while they were offline.
     * Permit motion toward a nearest exit face, including when the body is centered on it.
     * This is only for player escape; receiver motion must still reject all occupied sweeps.
     */
    public boolean retreats(AABB body, Vec3 displacement) {
        Vec3 offset = body.getCenter().subtract(center);
        Vec3 halfBody = new Vec3(body.getXsize(), body.getYsize(), body.getZsize()).scale(.5);
        Vec3[] world = {WORLD_X, WORLD_Y, WORLD_Z};
        Vec3[] local = {axisX, axisY, axisZ};
        var exit = new Exit();
        for (int i = 0; i < 3; i++) {
            exit.consider(world[i], offset, displacement, radius(world[i]) + project(halfBody, world[i]));
            exit.consider(local[i], offset, displacement, radius(local[i]) + project(halfBody, local[i]));
        }
        for (Vec3 a : world) {
            for (Vec3 b : local) {
                Vec3 cross = a.cross(b);
                double length = cross.length();
                if (length > EPSILON) {
                    Vec3 axis = cross.scale(1 / length);
                    exit.consider(axis, offset, displacement, radius(axis) + project(halfBody, axis));
                }
            }
        }
        return exit.retreat;
    }

    /**
     * Fraction of an axis-aligned body's displacement allowed by this piece. A touching
     * body can move along the surface or away from it; a penetrating body starts at zero.
     */
    public double sweep(AABB body, Vec3 displacement) {
        if (!bounds().intersects(body.expandTowards(displacement))) {
            return 1;
        }
        Vec3 offset = body.getCenter().subtract(center);
        Vec3 halfBody = new Vec3(body.getXsize(), body.getYsize(), body.getZsize()).scale(.5);
        var interval = new Interval();
        Vec3[] world = {WORLD_X, WORLD_Y, WORLD_Z};
        Vec3[] local = {axisX, axisY, axisZ};
        for (int i = 0; i < 3; i++) {
            if (!restrict(interval, world[i], halfBody, offset, displacement)
                    || !restrict(interval, local[i], halfBody, offset, displacement)) {
                return 1;
            }
        }
        for (Vec3 a : world) {
            for (Vec3 b : local) {
                Vec3 cross = a.cross(b);
                double length = cross.length();
                if (length > EPSILON && !restrict(interval, cross.scale(1 / length), halfBody, offset, displacement)) {
                    return 1;
                }
            }
        }
        return interval.enter;
    }

    /** First intersection along a ray segment, or positive infinity if it misses. */
    public double clip(Vec3 start, Vec3 end) {
        Vec3 offset = start.subtract(center);
        Vec3 direction = end.subtract(start);
        var interval = new Interval();
        if (interval.restrict(offset.dot(axisX), direction.dot(axisX), halfSize.x, true)
                && interval.restrict(offset.dot(axisY), direction.dot(axisY), halfSize.y, true)
                && interval.restrict(offset.dot(axisZ), direction.dot(axisZ), halfSize.z, true)) {
            return interval.enter;
        }
        return Double.POSITIVE_INFINITY;
    }

    private double radius(Vec3 axis) {
        return halfSize.x * Math.abs(axis.dot(axisX))
                + halfSize.y * Math.abs(axis.dot(axisY))
                + halfSize.z * Math.abs(axis.dot(axisZ));
    }

    private boolean restrict(Interval interval, Vec3 axis, Vec3 body, Vec3 offset, Vec3 displacement) {
        return interval.restrict(offset.dot(axis), displacement.dot(axis), radius(axis) + project(body, axis), false);
    }

    private static double project(Vec3 half, Vec3 axis) {
        return Math.abs(axis.x) * half.x + Math.abs(axis.y) * half.y + Math.abs(axis.z) * half.z;
    }

    private static final class Exit {
        double depth = Double.POSITIVE_INFINITY;
        boolean retreat;

        void consider(Vec3 axis, Vec3 offset, Vec3 displacement, double radius) {
            double coordinate = offset.dot(axis);
            double distance = radius - Math.abs(coordinate);
            double shift = displacement.dot(axis);
            boolean away = Math.abs(shift) > EPSILON && coordinate * shift >= -EPSILON * EPSILON;
            if (distance < depth - EPSILON) {
                depth = distance;
                retreat = away;
            } else if (Math.abs(distance - depth) <= EPSILON) {
                retreat |= away;
            }
        }
    }

    private static final class Interval {
        double enter;
        double exit = 1;

        boolean restrict(double offset, double speed, double radius, boolean touchCounts) {
            if (Math.abs(speed) < EPSILON) {
                return touchCounts ? Math.abs(offset) <= radius : Math.abs(offset) < radius - EPSILON;
            }
            double a = (-radius - offset) / speed;
            double b = (radius - offset) / speed;
            enter = Math.max(enter, Math.min(a, b));
            exit = Math.min(exit, Math.max(a, b));
            return touchCounts ? enter <= exit : enter < exit - EPSILON;
        }
    }
}
