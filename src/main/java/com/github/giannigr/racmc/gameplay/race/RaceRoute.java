package com.github.giannigr.racmc.gameplay.race;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Native center references for ranking riders between the two gates of a leg. */
record RaceRoute(List<RaceGate> gates, List<Leg> legs, int laps, boolean startBehindLine) {
    RaceRoute {
        gates = List.copyOf(gates);
        legs = List.copyOf(legs);
        if (gates.size() < 2 || gates.size() != legs.size() || laps <= 0) {
            throw new IllegalArgumentException("Invalid race circuit");
        }
    }

    boolean facesBackward(int nextGate, Vec3 point, float yaw) {
        // A missed checkpoint can leave progression on a distant leg, even after the rider
        // has reached a bend. Use the local driving direction; prefer the expected leg on ties.
        Projection nearest = legs.get(nextGate).project(point);
        for (int index = 0; index < legs.size(); index++) {
            if (index == nextGate) continue;
            Projection candidate = legs.get(index).project(point);
            if (candidate.separation < nearest.separation) nearest = candidate;
        }
        return nearest.direction.normalize().dot(Vec3.directionFromRotation(0, yaw)) < -1e-6;
    }

    record Leg(List<Segment> segments, double length) {
        static Leg along(List<Vec3> points) {
            List<Segment> segments = new ArrayList<>();
            double distance = 0;
            for (int i = 1; i < points.size(); i++) {
                Vec3 from = points.get(i - 1);
                Vec3 to = points.get(i);
                if (!RaceGate.finite(from) || !RaceGate.finite(to)) {
                    throw new IllegalArgumentException("Invalid race leg point");
                }
                Vec3 offset = to.subtract(from);
                double length = offset.length();
                if (length == 0) continue;
                segments.add(new Segment(from, offset, distance, length));
                distance += length;
            }
            if (segments.isEmpty() || !Double.isFinite(distance)) {
                throw new IllegalArgumentException("Invalid race leg length");
            }
            return new Leg(List.copyOf(segments), distance);
        }

        private Projection project(Vec3 point) {
            double closest = Double.POSITIVE_INFINITY;
            double distance = 0;
            Vec3 direction = segments.getFirst().offset;
            for (Segment segment : segments) {
                Vec3 delta = point.subtract(segment.from);
                double along = Mth.clamp(delta.dot(segment.offset) / (segment.length * segment.length), 0, 1);
                double separation = delta.subtract(segment.offset.scale(along)).lengthSqr();
                if (separation < closest) {
                    closest = separation;
                    distance = segment.distance + segment.length * along;
                    direction = segment.offset;
                }
            }
            return new Projection(distance, direction, closest);
        }

        double progress(Vec3 point) {
            // Ranking can approach the next gate, but never rank as if it was actually crossed.
            return Math.min(0.999, project(point).distance / length);
        }

        double distanceToSqr(Vec3 point) {
            return project(point).separation;
        }
    }

    private record Segment(Vec3 from, Vec3 offset, double distance, double length) {}
    private record Projection(double distance, Vec3 direction, double separation) {}
}
