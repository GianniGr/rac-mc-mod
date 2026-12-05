package com.github.giannigr.racmc.gameplay.taxi;

import java.util.List;
import java.util.Objects;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** One authored shuttle link. Positions are block-space pivots; yaw follows Minecraft's convention. */
public record TaxiRoute(Rail outbound, Rail inbound, Deck deck) {
    public TaxiRoute {
        Objects.requireNonNull(deck);
        if (!outbound.source().equals(inbound.destination()) || !outbound.destination().equals(inbound.source())) {
            throw new IllegalArgumentException("Taxi rails must independently join the same stops");
        }
    }

    public Rail departure(Stop stop) {
        if (outbound.source().equals(stop)) return outbound;
        if (inbound.source().equals(stop)) return inbound;
        throw new IllegalArgumentException("Stop is outside this taxi link");
    }

    public record Stop(int id, Pose pose) {
        public Stop {
            Objects.requireNonNull(pose);
        }
    }

    public record Pose(Vec3 pivot, float yaw) {
        public Pose {
            if (!Double.isFinite(pivot.x) || !Double.isFinite(pivot.y) || !Double.isFinite(pivot.z)
                    || !Float.isFinite(yaw)) throw new IllegalArgumentException("Invalid taxi pose");
            yaw = Mth.wrapDegrees(yaw);
        }

        /** Move an upright feet anchor with this cab's rigid transform, independently of its look direction. */
        public Vec3 carryTo(Pose to, Vec3 feet) {
            double turn = Math.toRadians((double) to.yaw - yaw);
            Vec3 offset = feet.subtract(pivot);
            double cos = Math.cos(turn);
            double sin = Math.sin(turn);
            return to.pivot.add(offset.x * cos - offset.z * sin, offset.y, offset.x * sin + offset.z * cos);
        }
    }

    /** A linear pivot interval with an explicit turn, including which way a half-turn goes. */
    public record Segment(Pose from, Pose to, float signedTurn) {
        public Segment {
            if (!Float.isFinite(signedTurn) || Math.abs(signedTurn) > 180
                    || Math.abs(Mth.wrapDegrees(from.yaw() + signedTurn - to.yaw())) > 0.0001F) {
                throw new IllegalArgumentException("Taxi interval turn does not match endpoint yaw");
            }
        }

        /** Maximum distance between the anchor arc and its chord (also valid with linear pivot motion). */
        double arcMargin(Vec3 offset) {
            double radius = offset.horizontalDistance();
            // Sagitta of the local anchor arc. Linear pivot translation is already in the endpoint union.
            double sine = Math.sin(Math.toRadians(signedTurn) / 4);
            return 2 * radius * sine * sine;
        }
    }

    /** All intervals between two published poses in one server tick. */
    public record Motion(List<Segment> segments) {
        public Motion {
            segments = List.copyOf(segments);
            if (segments.isEmpty()) throw new IllegalArgumentException("Empty taxi motion");
            for (int i = 1; i < segments.size(); i++) {
                if (!segments.get(i - 1).to().equals(segments.get(i).from())) {
                    throw new IllegalArgumentException("Disconnected taxi motion");
                }
            }
        }

        public static Motion stationary(Pose pose) {
            return new Motion(List.of(new Segment(pose, pose, 0)));
        }

        public Pose from() { return segments.getFirst().from(); }
        public Pose to() { return segments.getLast().to(); }
    }

    public record Rail(Stop source, Stop destination, List<Motion> ticks) {
        public Rail {
            ticks = List.copyOf(ticks);
            if (source.id() == destination.id() || ticks.isEmpty()) {
                throw new IllegalArgumentException("Taxi rail needs distinct stops and motion");
            }
            Pose pose = source.pose();
            for (Motion motion : ticks) {
                if (!pose.equals(motion.from())) throw new IllegalArgumentException("Disconnected taxi rail");
                pose = motion.to();
            }
            if (!pose.equals(destination.pose())) throw new IllegalArgumentException("Taxi rail misses its dock");
        }
    }

    /** The admitted collision deck, also used by ordinary walking on the cab. Bounds only find candidates. */
    public interface Deck {
        AABB bounds(Pose pose);
        boolean supports(Pose pose, AABB uprightBody);
    }
}
