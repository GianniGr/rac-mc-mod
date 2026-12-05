package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Native landmark routes for the waterfront shuttle. All intermediate waypoints are authored in block space. */
final class TaxiRoute {
    enum Stop {
        LANDING(328.969, 124.570, 64.000, 1.61234, new Vec3(62.5, 54, 123.5), "race plaza"),
        PLAZA(307.040, 206.004, 99.970, .60214, new Vec3(44.5, 83, 59.5), "landing");

        final Vec3 dock;
        final Vec3 pad;
        final float yaw;
        final String destination;

        Stop(double x, double y, double z, double bearing, Vec3 pad, String destination) {
            dock = RilgarCourseTransform.sourceToWorld(x, y, z);
            yaw = RilgarCourseTransform.sourceToWorldYaw(bearing);
            this.pad = pad;
            this.destination = destination;
        }

        Stop other() { return this == LANDING ? PLAZA : LANDING; }
        TaxiRoute departure() { return this == LANDING ? OUTBOUND : RETURN; }
    }

    // 68: across the waterfront, then west around the frontage and up toward the plaza.
    static final TaxiRoute OUTBOUND = new TaxiRoute(Stop.LANDING, List.of(
            at(59, 56.6, 121), at(46, 58, 117), at(36, 60, 115),
            at(28, 63, 109), at(24.5, 67, 98), at(25, 73, 88),
            at(30, 78.5, 78), at(39, 81.5, 70), at(48, 82.7, 65)));

    // 67: sweep east and down, arc west across the waterfront, loop out over the bay,
    // then approach the landing from the water side.
    static final TaxiRoute RETURN = new TaxiRoute(Stop.PLAZA, List.of(
            at(49, 82.8, 64.5), at(63, 81, 64), at(76, 77.5, 72),
            at(81.5, 73, 81), at(78, 72, 87), at(60, 73, 94),
            at(44, 71, 102), at(31, 68, 113), at(24.5, 65.5, 129),
            at(26, 63, 148), at(33, 62, 160), at(40, 61, 163.5),
            at(51, 58.5, 156), at(58, 56, 144), at(62, 56.2, 125)));

    static final double SPEED = .58;
    static final int SWEEP_STEPS = 3;
    private static final double ACCELERATION_DISTANCE = 4;
    private static final double STEERING_LOOK = .85;
    private static final int CURVE_STEPS = 12;

    record Pose(Vec3 pivot, float yaw) {}
    private record Sample(double distance, Vec3 point) {}

    final Stop source;
    private final List<Sample> samples;
    final double length;
    private final double departureLength;
    private final double approachStart;

    private TaxiRoute(Stop source, List<Vec3> rail) {
        this.source = source;
        var points = new ArrayList<Vec3>();
        points.add(source.dock);
        points.addAll(rail);
        points.add(source.other().dock);

        // Sample the authored smooth curve in memory to drive it by distance rather than by point index.
        // First/last connectors have the rail tangent on their inner ends and the dock yaw at rest.
        var curve = new ArrayList<Sample>();
        Vec3 last = source.dock;
        double distance = 0;
        curve.add(new Sample(distance, last));
        double departure = 0;
        double approach = 0;
        for (int i = 0; i < points.size() - 1; i++) {
            Vec3 from = points.get(i);
            Vec3 to = points.get(i + 1);
            Vec3 outgoing = tangent(points, i);
            Vec3 incoming = tangent(points, i + 1);
            if (i == points.size() - 2) approach = distance;
            for (int j = 1; j <= CURVE_STEPS; j++) {
                Vec3 point = hermite(from, to, outgoing, incoming, j / (double) CURVE_STEPS);
                distance += point.distanceTo(last);
                curve.add(new Sample(distance, point));
                last = point;
            }
            if (i == 0) departure = distance;
        }
        samples = List.copyOf(curve);
        length = distance;
        departureLength = departure;
        approachStart = approach;
    }

    double advance(double distance) {
        double edge = Math.min(distance, length - distance);
        double ramp = Mth.clamp(edge / ACCELERATION_DISTANCE, 0, 1);
        return Math.min(length, distance + Mth.lerp(Math.sqrt(ramp), .09, SPEED));
    }

    static double sweepDistance(double from, double to, int step) {
        return from + (to - from) * step / SWEEP_STEPS;
    }

    Pose pose(double distance) {
        if (distance <= 0) return new Pose(source.dock, source.yaw);
        if (distance >= length) return new Pose(source.other().dock, source.other().yaw);
        double d = distance;
        Vec3 point = point(d);
        Vec3 forward = point(Math.min(length, d + STEERING_LOOK))
                .subtract(point(Math.max(0, d - STEERING_LOOK)));
        float yaw = (float) Math.toDegrees(Math.atan2(-forward.x, forward.z));
        if (d < departureLength) yaw = Mth.rotLerp(ease(d / departureLength), source.yaw, yaw);
        if (d > approachStart) yaw = Mth.rotLerp(ease((d - approachStart) / (length - approachStart)),
                yaw, source.other().yaw);
        return new Pose(point, Mth.wrapDegrees(yaw));
    }

    private Vec3 point(double distance) {
        int low = 0;
        int high = samples.size() - 1;
        while (high - low > 1) {
            int mid = (low + high) / 2;
            if (samples.get(mid).distance() > distance) high = mid;
            else low = mid;
        }
        Sample a = samples.get(low);
        Sample b = samples.get(high);
        return a.point().lerp(b.point(), (distance - a.distance()) / (b.distance() - a.distance()));
    }

    private static Vec3 tangent(List<Vec3> points, int index) {
        int last = points.size() - 1;
        if (index == 0 || index == last) return Vec3.ZERO;
        Vec3 before = points.get(index).subtract(points.get(index - 1));
        Vec3 after = points.get(index + 1).subtract(points.get(index));
        return before.normalize().add(after.normalize()).scale(Math.min(before.length(), after.length()) * .5);
    }

    private static Vec3 hermite(Vec3 from, Vec3 to, Vec3 outgoing, Vec3 incoming, double t) {
        double square = t * t;
        double cube = square * t;
        return from.lerp(to, 3 * square - 2 * cube)
                .add(outgoing.scale(cube - 2 * square + t))
                .add(incoming.scale(cube - square));
    }

    private static float ease(double t) { return (float) (t * t * (3 - 2 * t)); }
    private static Vec3 at(double x, double y, double z) { return new Vec3(x, y, z); }
}
