package com.github.giannigr.racmc.gameplay.traversal.grind;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CollisionProfile.Transform;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Point;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1GrindPathSource.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Source order and source-unit W distances; the fitted feet line uses the exact profile transform. */
record DirectedGrindRoute(Path source, List<Segment> segments, Vec3 centre, double radius, List<Vec3> mounts,
                          double mountRadius, double scale, DirectedGrind.Fit fit) {
    record Cursor(int segment, double distance) {}

    record Segment(Vec3 from, Vec3 to, double chord) {
        Vec3 at(double distance) {
            return distance == chord ? to : from.lerp(to, distance / chord);
        }

        Vec3 perSourceUnit() { return to.subtract(from).scale(1 / chord); }
    }

    static DirectedGrindRoute from(Path path, Transform transform, DirectedGrind.Fit fit) {
        if (path.vertices().size() < 2 || !(path.sphere().radius() > 0) || !Float.isFinite(path.sphere().radius())) {
            return null;
        }
        var points = path.vertices().stream().map(vertex -> world(transform, vertex.position())
                .add(0, fit.feetOffset(), 0)).toList();
        if (!points.stream().allMatch(DirectedGrindRoute::bounded)) return null;
        int count = points.size() - (path.closed() ? 0 : 1);
        var segments = new ArrayList<Segment>(count);
        double length = 0;
        for (int i = 0; i < count; i++) {
            var from = points.get(i);
            var to = points.get((i + 1) % points.size());
            double chord = path.vertices().get(i).chord();
            double geometry = from.distanceTo(to) / transform.scale();
            // W is serialized as a float. Reject unusable or contradictory chords without replacing them with XYZ length.
            if (!(geometry > 1e-5 && chord > 0 && Math.abs(geometry - chord) <= geometry * 1e-3)) return null;
            segments.add(new Segment(from, to, chord));
            length += chord;
        }
        if (fit.maxStep() > length) return null;
        var centre = world(transform, path.sphere().centre());
        var mounts = fit.mounts().stream().map(point -> world(transform, point)).toList();
        double mountRadius = fit.mountRadius() * transform.scale();
        if (!bounded(centre) || !Double.isFinite(mountRadius * mountRadius)
                || !mounts.stream().allMatch(DirectedGrindRoute::bounded)) return null;
        var route = new DirectedGrindRoute(path, List.copyOf(segments), centre, path.sphere().radius() * transform.scale(),
                mounts, mountRadius, transform.scale(), fit);
        return route.hasMount() ? route : null;
    }

    private static Vec3 world(Transform transform, Point point) {
        return transform.sourceToWorld(point.x(), point.y(), point.z());
    }

    static boolean bounded(Vec3 point) {
        return Math.abs(point.x) <= 30_000_000 && Math.abs(point.y) <= 30_000_000 && Math.abs(point.z) <= 30_000_000;
    }

    private boolean hasMount() {
        var lift = new Vec3(0, fit.feetOffset(), 0);
        return mounts.stream().anyMatch(mount -> segments.stream()
                .anyMatch(segment -> mount.distanceToSqr(segment.at(project(mount.add(lift), segment)).subtract(lift))
                        < mountRadius * mountRadius));
    }

    private static double project(Vec3 point, Segment segment) {
        var direction = segment.to().subtract(segment.from());
        return Math.clamp(point.subtract(segment.from()).dot(direction) / direction.lengthSqr(), 0, 1)
                * segment.chord();
    }

    /** Ordinary boots.rs rail contact: source sphere, authored mount radius, nearest 3D point, then feet window. */
    Cursor contact(Vec3 feet, DirectedGrind.Approach approach) {
        if (feet.distanceToSqr(centre) > radius * radius
                || mounts.stream().noneMatch(mount -> mount.distanceToSqr(feet) <= mountRadius * mountRadius)) return null;
        Cursor nearest = null;
        double best = Double.POSITIVE_INFINITY;
        var liftedFeet = feet.add(0, fit.feetOffset(), 0);
        for (int i = 0; i < segments.size(); i++) {
            var segment = segments.get(i);
            double along = project(liftedFeet, segment);
            double distance = liftedFeet.distanceToSqr(segment.at(along));
            if (distance < best) {
                best = distance;
                nearest = new Cursor(i, along);
            }
        }
        var segment = segments.get(nearest.segment());
        if (!source.closed() && nearest.segment() == segments.size() - 1 && nearest.distance() == segment.chord()) {
            return null; // No forward ride left at an open terminal.
        }
        var delta = liftedFeet.subtract(segment.at(nearest.distance())).scale(1 / scale);
        double horizontal = approach == DirectedGrind.Approach.GROUND ? .3 : .9;
        return delta.horizontalDistanceSqr() < horizontal * horizontal && delta.y > -.5 && delta.y < .57
                ? forward(nearest.segment(), nearest.distance()) : null;
    }

    Cursor forward(int index, double distance) {
        if (distance < segments.get(index).chord()) return new Cursor(index, distance);
        return new Cursor(source.closed() ? (index + 1) % segments.size() : index + 1, 0);
    }

    Vec3 at(Cursor cursor) { return segments.get(cursor.segment()).at(cursor.distance()); }
}
