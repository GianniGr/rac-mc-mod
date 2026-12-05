package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Conservative continuous separation of rigid hulls turning about fixed world-Y pivots. */
public final class YawClearance {
    // A flush seam can round a few tenths of a micrometre into the neighboring float-authored pose.
    private static final double CONTACT_TOLERANCE = 5e-7;
    private static final int SUBDIVISIONS = 7;
    private static final Vec3 X = new Vec3(1, 0, 0);
    private static final Vec3 Y = new Vec3(0, 1, 0);
    private static final Vec3 Z = new Vec3(0, 0, 1);
    private static final List<Vec3> AXES = List.of(X, Y, Z);

    public record Hull(List<Vec3> points, List<Vec3> edges, List<Vec3> normals) {
        public Hull {
            points = List.copyOf(points);
            edges = List.copyOf(edges);
            normals = List.copyOf(normals);
            if (points.isEmpty()) throw new IllegalArgumentException("Empty yaw-clearance hull");
        }

        public static Hull ofTriangles(List<Triangle> faces) {
            var points = new ArrayList<Vec3>();
            var edges = new ArrayList<Vec3>();
            var normals = new ArrayList<Vec3>();
            for (var face : faces) {
                var ab = face.b().subtract(face.a());
                var bc = face.c().subtract(face.b());
                var ca = face.a().subtract(face.c());
                var normal = ab.cross(bc);
                points.addAll(List.of(face.a(), face.b(), face.c()));
                edges.addAll(List.of(ab, bc, ca));
                // In-plane axes also separate coplanar disjoint faces.
                normals.addAll(List.of(normal, normal.cross(ab), normal.cross(bc), normal.cross(ca)));
            }
            return new Hull(points.stream().distinct().toList(), directions(edges), directions(normals));
        }

        public static Hull ofBox(AABB box) {
            var points = new ArrayList<Vec3>(8);
            for (double x : new double[] {box.minX, box.maxX}) {
                for (double y : new double[] {box.minY, box.maxY}) {
                    for (double z : new double[] {box.minZ, box.maxZ}) points.add(new Vec3(x, y, z));
                }
            }
            return new Hull(points, AXES, AXES);
        }

        private static List<Vec3> directions(List<Vec3> vectors) {
            var result = new ArrayList<Vec3>();
            for (var vector : vectors) {
                double length = vector.length();
                if (length <= 1e-12) continue;
                var axis = vector.scale(1 / length);
                if (result.stream().noneMatch(other -> Math.abs(other.dot(axis)) > 1 - 1e-12)) result.add(axis);
            }
            return result;
        }
    }

    /** The hull is expressed at the beginning of the arc, with yaw in radians. */
    public static final class Arc {
        private final Hull hull;
        private final Vec3 pivot;
        private final double yaw;
        private final AABB bounds;

        public Arc(Hull hull, Vec3 pivot, double yaw) {
            if (!Double.isFinite(yaw) || Math.abs(yaw) > Math.PI) {
                throw new IllegalArgumentException("Invalid bounded yaw arc");
            }
            this.hull = hull;
            this.pivot = pivot;
            this.yaw = yaw;
            var x = project(X, 0, 1);
            var y = project(Y, 0, 1);
            var z = project(Z, 0, 1);
            bounds = new AABB(x.min, y.min, z.min, x.max, y.max, z.max).inflate(CONTACT_TOLERANCE);
        }

        public static Arc fixed(Hull hull) { return new Arc(hull, Vec3.ZERO, 0); }
        public AABB bounds() { return bounds; }
        public Hull hull() { return hull; }

        private Range project(Vec3 axis, double from, double to) {
            double min = Double.POSITIVE_INFINITY;
            double max = Double.NEGATIVE_INFINITY;
            double lower = Math.min(from * yaw, to * yaw);
            double upper = Math.max(from * yaw, to * yaw);
            if (upper == 0 && lower == 0) {
                for (var point : hull.points) {
                    double projection = axis.dot(point);
                    min = Math.min(min, projection);
                    max = Math.max(max, projection);
                }
                return new Range(min, max);
            }
            double sinLow = Math.sin(lower), cosLow = Math.cos(lower);
            double sinHigh = Math.sin(upper), cosHigh = Math.cos(upper);
            double centerProjection = axis.dot(pivot);
            for (var point : hull.points) {
                double x = point.x - pivot.x, z = point.z - pivot.z;
                double a = axis.x * x + axis.z * z;
                double b = axis.x * z - axis.z * x;
                double center = centerProjection + axis.y * (point.y - pivot.y);
                double start = center + a * cosLow + b * sinLow;
                double end = center + a * cosHigh + b * sinHigh;
                min = Math.min(min, Math.min(start, end));
                max = Math.max(max, Math.max(start, end));
                if (lower == upper) continue;
                double phase = Math.atan2(b, a);
                double radius = Math.hypot(a, b);
                if (betweenTurns(phase, lower, upper)) max = Math.max(max, center + radius);
                if (betweenTurns(phase + Math.PI, lower, upper)) min = Math.min(min, center - radius);
            }
            return new Range(min, max);
        }
    }

    private record Range(double min, double max) {
        boolean separates(Range other) {
            return max <= other.min + CONTACT_TOLERANCE || other.max <= min + CONTACT_TOLERANCE;
        }
    }

    private YawClearance() {}

    /** An unresolved interval is blocked. Exact poses, not voxel proxies or endpoint interpolation, bound each arc. */
    public static boolean disjoint(Arc first, Arc second) {
        return !first.bounds().intersects(second.bounds()) || disjoint(first, second, 0, 1, SUBDIVISIONS);
    }

    private static boolean disjoint(Arc first, Arc second, double from, double to, int remaining) {
        double mid = (from + to) / 2;
        var axes = new ArrayList<>(AXES);
        double firstYaw = first.yaw * mid;
        double secondYaw = second.yaw * mid;
        first.hull.normals.forEach(normal -> axes.add(rotate(normal, firstYaw)));
        second.hull.normals.forEach(normal -> axes.add(rotate(normal, secondYaw)));
        for (var a : first.hull.edges) {
            var edge = rotate(a, firstYaw);
            for (var b : second.hull.edges) axes.add(edge.cross(rotate(b, secondYaw)));
        }
        boolean midpointSeparated = false;
        for (var axis : axes) {
            double length = axis.length();
            if (length <= 1e-12) continue;
            var unit = axis.scale(1 / length);
            if (!first.project(unit, mid, mid).separates(second.project(unit, mid, mid))) continue;
            midpointSeparated = true;
            if (first.project(unit, from, to).separates(second.project(unit, from, to))) return true;
        }
        return midpointSeparated && remaining > 0
                && disjoint(first, second, from, mid, remaining - 1)
                && disjoint(first, second, mid, to, remaining - 1);
    }

    private static Vec3 rotate(Vec3 point, double yaw) {
        double cos = Math.cos(yaw);
        double sin = Math.sin(yaw);
        return new Vec3(point.x * cos + point.z * sin, point.y, point.z * cos - point.x * sin);
    }

    private static boolean betweenTurns(double phase, double low, double high) {
        double turn = Math.ceil((low - phase) / (Math.PI * 2));
        return phase + turn * Math.PI * 2 <= high;
    }
}
