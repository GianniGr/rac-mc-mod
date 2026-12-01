package com.github.giannigr.racmc.client.pyrocitor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import net.minecraft.world.phys.Vec3;

/** Cosmetic nozzle join and textured jet intervals. The accepted endpoint is a hard limit. */
final class PyrocitorJet {
    static final int LIFE = 7;
    private static final double SPEED = 16.0 / 3 / 20;
    private static final double CELL_LENGTH = .29;
    private static final double JOIN_LENGTH = 1.05;
    private static final double COLLISION_GAP = .05;

    record Socket(Vec3 lip, Vec3 bore) {}
    record Cell(double begin, double end, int frame, float fade) {}

    record Span(Vec3 from, Vec3 axis, double length, double start, double join,
                Vec3 lateral, Vec3 tangent) {
        Vec3 at(double distance) {
            Vec3 point = from.add(axis.scale(distance));
            if (distance >= join) return point;
            double t = (distance - start) / (join - start);
            double remain = 1 - t;
            // Hermite join: the real displayed bore at the lip, then the native line and tangent.
            return point.add(lateral.scale((1 + 2 * t) * remain * remain))
                    .add(tangent.scale(t * remain * remain * (join - start)));
        }

        float width(double distance) {
            double progress = (distance - start) / (length - start);
            // Width increases along the jet, but very short wall-limited bursts stay small.
            return (float) Math.min(.075 + .20 * Math.sqrt(Math.max(0, progress)),
                    .055 + .22 * (length - start));
        }

        List<Cell> cells(double time, double age, long ownerSeed) {
            float fade = (float) Math.clamp(1 - age / LIFE, 0, 1);
            if (fade == 0) return List.of();
            int count = Math.clamp((int) Math.ceil((length - start) / CELL_LENGTH), 1, 16);
            double step = (length - start) / count;
            double flow = time * SPEED / CELL_LENGTH + (ownerSeed & 7) / 8.0;
            long phase = (long) Math.floor(flow);
            double shift = (flow - phase - .5) * step * .7;
            var cells = new ArrayList<Cell>(count);
            for (int i = 0; i < count; i++) {
                double begin = i == 0 ? start : start + (i - .38) * step + shift;
                double end = i == count - 1 ? length : start + (i + 1.38) * step + shift;
                cells.add(new Cell(Math.max(start, begin), Math.min(length, end), (int) ((i * 3 - phase) & 7),
                        fade * (i == count - 1 && count > 1 ? .75f : 1)));
            }
            return cells;
        }
    }

    private PyrocitorJet() {}

    /** A non-null trace result denotes the first collision point on that segment. */
    static Span fit(Vec3 from, Vec3 end, Socket socket, BiFunction<Vec3, Vec3, Vec3> trace) {
        Vec3 span = end.subtract(from);
        double length = span.length();
        if (length <= 1e-4) return null;
        Vec3 axis = span.scale(1 / length);
        Vec3 blocked = trace.apply(from, end);
        if (blocked != null) length = Math.min(length, blocked.subtract(from).dot(axis) - COLLISION_GAP);
        if (length <= 1e-4) return null;

        var nativeSpan = new Span(from, axis, length, 0, 0, Vec3.ZERO, Vec3.ZERO);
        if (socket == null) return nativeSpan;
        Vec3 offset = socket.lip().subtract(from);
        double start = offset.dot(axis);
        double alignment = socket.bore().dot(axis);
        if (offset.lengthSqr() > 1.05 * 1.05 || start < 0 || start > .90 || length - start < .08 || alignment < .89
                || trace.apply(from, socket.lip()) != null) return nativeSpan;

        // A world-held lip can sit farther forward than the first-person projection.
        double join = Math.min(length, Math.max(JOIN_LENGTH, start + .65));
        var joined = new Span(from, axis, length, start, join,
                offset.subtract(axis.scale(start)), socket.bore().scale(1 / alignment).subtract(axis));
        int checks = (int) Math.ceil((join - start) / .16);
        Vec3 point = socket.lip();
        for (int i = 1; i <= checks; i++) {
            Vec3 next = joined.at(start + i * (join - start) / checks);
            if (trace.apply(point, next) != null) return nativeSpan;
            point = next;
        }
        return joined;
    }
}
