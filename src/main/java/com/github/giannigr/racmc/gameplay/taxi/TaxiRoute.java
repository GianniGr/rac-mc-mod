package com.github.giannigr.racmc.gameplay.taxi;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** One authored shuttle link. Positions are block-space pivots; yaw follows Minecraft's convention. */
public record TaxiRoute(Rail outbound, Rail inbound, Deck deck) {
    private static final double CARRY_REACH = 1;
    // Leave room for roundoff when the rigid transform subtracts world-space coordinates.
    private static final double CARRY_BUDGET = CARRY_REACH - 1E-6;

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

    public static boolean withinCarryReach(Vec3 displacement) {
        return displacement.lengthSqr() <= CARRY_REACH * CARRY_REACH;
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

        /** Bound the net rigid displacement; the actual swept intervals still need collision checks. */
        boolean withinCarryBudget(double radius) {
            double turn = Math.toRadians((double) to().yaw() - from().yaw());
            double chord = 2 * radius * Math.abs(Math.sin(turn / 2));
            return from().pivot().distanceTo(to().pivot()) + chord <= CARRY_BUDGET;
        }

        /** Keep the authored cadence when safe; retain the exact rest of the sweep for later ticks. */
        @Nullable CarryStep carryStep(double radius) {
            if (!Double.isFinite(radius)) return null;
            Motion head = this;
            var tail = new ArrayDeque<Segment>();
            while (!head.withinCarryBudget(radius)) {
                var halves = head.bisect();
                if (halves.isEmpty()) return null;
                for (var segment : halves.getLast().segments().reversed()) tail.addFirst(segment);
                head = halves.getFirst();
            }
            return new CarryStep(head, tail.isEmpty() ? null : new Motion(List.copyOf(tail)));
        }

        /** Split at an existing sweep sample, or bisect one linear/signed-turn interval. */
        private List<Motion> bisect() {
            if (segments.size() > 1) {
                int middle = segments.size() / 2;
                return List.of(new Motion(segments.subList(0, middle)), new Motion(segments.subList(middle, segments.size())));
            }
            var segment = segments.getFirst();
            double turn = segment.signedTurn()
                    + Mth.wrapDegrees((double) to().yaw() - from().yaw() - segment.signedTurn());
            var middle = new Pose(from().pivot().lerp(to().pivot(), .5), (float) (from().yaw() + turn / 2));
            if (middle.equals(from()) || middle.equals(to())) return List.of();
            return List.of(new Motion(List.of(new Segment(from(), middle, Mth.wrapDegrees(middle.yaw() - from().yaw())))),
                    new Motion(List.of(new Segment(middle, to(), Mth.wrapDegrees(to().yaw() - middle.yaw())))));
        }
    }

    record CarryStep(Motion head, @Nullable Motion tail) {}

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

        default double horizontalRadius(Pose pose) {
            // Use the cab's local axes so yaw alone does not inflate the radius of its bounds.
            var pivot = pose.pivot();
            var box = bounds(new Pose(pivot, 0));
            double x = Math.max(Math.abs(box.minX - pivot.x), Math.abs(box.maxX - pivot.x));
            double z = Math.max(Math.abs(box.minZ - pivot.z), Math.abs(box.maxZ - pivot.z));
            return Math.hypot(x, z);
        }
    }
}
