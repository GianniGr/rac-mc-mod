package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import java.util.function.DoubleFunction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Conservative continuous triangle-surface clearance against an immutable mesh. A caller supplies the
 * actual interpolation and a bound on each vertex's speed per unit of interpolation time.
 */
public final class TriangleSweep {
    private static final double EPS = 1e-7;
    private static final int MAX_DEPTH = 14;
    private static final int MAX_SAMPLES = 16_384;

    public enum Status { CLEAR, CONTACT, UNRESOLVED }
    /** Baked face ID and sample are meaningful for contact or unresolved results with an addressed face. */
    public record Result(Status status, int face, double sample, double gap) {}
    private static final Result CLEAR = new Result(Status.CLEAR, -1, Double.NaN, Double.NaN);

    private final TriangleMesh mesh;
    private int remaining = MAX_SAMPLES;

    public TriangleSweep(TriangleMesh mesh) {
        this.mesh = mesh;
    }

    /** A budget is shared across all faces and intervals submitted to this instance. */
    public Result face(DoubleFunction<Triangle> at, double speed) {
        if (!Double.isFinite(speed) || speed < 0) throw new IllegalArgumentException("Invalid bound on triangle motion");
        Triangle start = at.apply(0);
        var bounds = new AABB(start.a(), start.b()).minmax(new AABB(start.c(), start.c())).inflate(speed + EPS);
        Result unresolved = CLEAR;
        for (int id : mesh.nearby(bounds).triangleIds()) {
            var result = certify(at, mesh.triangle(id), id, speed, 0, 1, MAX_DEPTH);
            if (result.status() == Status.CONTACT) return result;
            if (result.status() == Status.UNRESOLVED) {
                if (remaining == 0) return result;
                if (unresolved.status() == Status.CLEAR) unresolved = result;
            }
        }
        return unresolved;
    }

    private Result certify(DoubleFunction<Triangle> at, Triangle baked, int id, double speed,
                           double low, double high, int depth) {
        double mid = (low + high) * .5;
        if (remaining == 0) return new Result(Status.UNRESOLVED, id, mid, Double.NaN);
        remaining--;
        double gap = gap(at.apply(mid), baked);
        // The midpoint's separating axis stays fixed over this interval, even if it is no longer optimal.
        if (gap > speed * (high - low) * .5 + EPS) return CLEAR;
        if (gap < -EPS) return new Result(Status.CONTACT, id, mid, gap);
        if (depth == 0 || speed == 0) return new Result(Status.UNRESOLVED, id, mid, gap);
        var left = certify(at, baked, id, speed, low, mid, depth - 1);
        if (left.status() == Status.CONTACT || remaining == 0) {
            return left.status() == Status.CLEAR ? new Result(Status.UNRESOLVED, id, mid, gap) : left;
        }
        var right = certify(at, baked, id, speed, mid, high, depth - 1);
        return right.status() == Status.CONTACT || left.status() == Status.CLEAR ? right : left;
    }

    private static double gap(Triangle a, Triangle b) {
        var ea = edges(a);
        var eb = edges(b);
        var na = ea[0].cross(ea[1]);
        var nb = eb[0].cross(eb[1]);
        double best = Math.max(axisGap(na, a, b), axisGap(nb, a, b));
        for (Vec3 ae : ea) {
            best = Math.max(best, axisGap(na.cross(ae), a, b));
            for (Vec3 be : eb) best = Math.max(best, axisGap(ae.cross(be), a, b));
        }
        for (Vec3 be : eb) best = Math.max(best, axisGap(nb.cross(be), a, b));
        return best;
    }

    private static Vec3[] edges(Triangle triangle) {
        return new Vec3[]{triangle.b().subtract(triangle.a()), triangle.c().subtract(triangle.b()),
                triangle.a().subtract(triangle.c())};
    }

    private static double axisGap(Vec3 axis, Triangle a, Triangle b) {
        double length = axis.length();
        if (length <= 1e-12) return Double.NEGATIVE_INFINITY;
        double a0 = 0, a1 = a.b().subtract(a.a()).dot(axis), a2 = a.c().subtract(a.a()).dot(axis);
        double b0 = b.a().subtract(a.a()).dot(axis), b1 = b.b().subtract(a.a()).dot(axis),
                b2 = b.c().subtract(a.a()).dot(axis);
        double minA = Math.min(a0, Math.min(a1, a2)), maxA = Math.max(a0, Math.max(a1, a2));
        double minB = Math.min(b0, Math.min(b1, b2)), maxB = Math.max(b0, Math.max(b1, b2));
        return Math.max(minA - maxB, minB - maxA) / length;
    }
}
