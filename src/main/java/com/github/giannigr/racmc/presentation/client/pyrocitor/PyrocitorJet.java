package com.github.giannigr.racmc.presentation.client.pyrocitor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A straight cosmetic jet constrained to the accepted span's terminal planes. */
final class PyrocitorJet {
    static final int LIFE = 7;
    private static final double SPEED = 16.0 / 3 / 20;
    private static final double CELL_LENGTH = .29;
    private static final double COLLISION_GAP = .05;

    record Socket(Vec3 lip, Vec3 bore) {}
    record Cell(double begin, double end, int frame, float fade) {}

    record Span(Vec3 from, Vec3 end, Vec3 paidAxis, double length) {
        // Distances are measured along the paid axis, including for a diagonal jet.
        Vec3 at(double distance) {
            return from.lerp(end, distance / length);
        }

        float width(double distance) {
            // Width increases along the jet, but very short wall-limited bursts stay small.
            return (float) Math.min(.075 + .20 * Math.sqrt(distance / length), .055 + .22 * length);
        }

        List<Cell> cells(double time, double age, long ownerSeed) {
            return cells(time, age, ownerSeed, false);
        }

        List<Cell> cells(double time, double age, long ownerSeed, boolean gold) {
            float fade = (float) Math.clamp(1 - age / life(gold), 0, 1);
            if (fade == 0) return List.of();
            int count = (int) Math.ceil(length / CELL_LENGTH);
            double step = length / count;
            double flow = time * SPEED / CELL_LENGTH + (ownerSeed & 7) / 8.0;
            long phase = (long) Math.floor(flow);
            double shift = (flow - phase - .5) * step * .7;
            var cells = new ArrayList<Cell>(count);
            for (int i = 0; i < count; i++) {
                double begin = i == 0 ? 0 : (i - .38) * step + shift;
                double end = i == count - 1 ? length : (i + 1.38) * step + shift;
                cells.add(new Cell(Math.max(0, begin), Math.min(length, end), (int) ((i * 3 - phase) & 7),
                        fade * (i == count - 1 && count > 1 ? .75f : 1)));
            }
            return cells;
        }
    }

    private PyrocitorJet() {}

    static double life(boolean gold) { return gold ? LIFE * 1.5 : LIFE; }

    /** A non-null trace result denotes the first collision point on that segment. */
    static Span fit(Vec3 from, Vec3 end, Socket socket, BiFunction<Vec3, Vec3, Vec3> trace) {
        Vec3 span = end.subtract(from);
        double length = span.length();
        if (length <= 1e-4) return null;
        Vec3 axis = span.scale(1 / length);
        Vec3 blocked = trace.apply(from, end);
        if (blocked != null) length = Math.min(length, blocked.subtract(from).dot(axis) - COLLISION_GAP);
        if (length <= 1e-4) return null;

        Vec3 tip = blocked == null ? end : from.add(axis.scale(length));
        var nativeSpan = new Span(from, tip, axis, length);
        if (socket == null) return nativeSpan;
        Vec3 lip = socket.lip();
        Vec3 offset = lip.subtract(from);
        double start = offset.dot(axis);
        if (offset.lengthSqr() > 1.05 * 1.05 || start < 0 || start > .90 || length - start < .08
                || socket.bore().dot(axis) < .96 || socket.bore().dot(tip.subtract(lip).normalize()) < .96
                || trace.apply(from, lip) != null || trace.apply(lip, tip) != null) return nativeSpan;
        return new Span(lip, tip, axis, length - start);
    }

    /** Test the card interior as well as its edges against one block collision box. */
    static boolean intersectsCard(List<Vec3> card, AABB box) {
        List<Vec3> polygon = card;
        for (var axis : Direction.Axis.values()) {
            polygon = clipFace(polygon, axis, box.min(axis), 1);
            if (polygon.isEmpty()) return false;
            polygon = clipFace(polygon, axis, box.max(axis), -1);
            if (polygon.isEmpty()) return false;
        }
        return true;
    }

    private static List<Vec3> clipFace(List<Vec3> polygon, Direction.Axis axis, double plane, int inward) {
        var result = new ArrayList<Vec3>(polygon.size() + 1);
        Vec3 previous = polygon.getLast();
        double before = inward * (previous.get(axis) - plane);
        for (Vec3 current : polygon) {
            double after = inward * (current.get(axis) - plane);
            if ((before < 0) != (after < 0)) result.add(previous.lerp(current, before / (before - after)));
            if (after >= 0) result.add(current);
            previous = current;
            before = after;
        }
        return result;
    }
}
