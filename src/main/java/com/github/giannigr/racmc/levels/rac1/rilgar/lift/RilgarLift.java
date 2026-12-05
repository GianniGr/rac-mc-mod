package com.github.giannigr.racmc.levels.rac1.rilgar.lift;

import com.github.giannigr.racmc.games.rac1.asset.level.RilgarLiftMedia.Definition;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.Input;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.Pose;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.Route;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.State;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.Direction.Axis;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** An authored class-877 task and its accepted world-space collision geometry. */
public final class RilgarLift {
    private static final double SUPPORT = .0025;
    private static final int SUBDIVISIONS = 12;

    public record Frame(long revision, State task, Pose pose, List<Triangle> triangles, TriangleMesh deck, AABB bounds) {}

    public record Actor(UUID id, Vec3 feet, AABB body, boolean grounded, boolean eligible, boolean staticFooting) {}

    /** Face point and feet anchor are separate in the deck's local coordinate frame. */
    public record Contact(Frame frame, int face, Vec3 localPoint, Vec3 localFeet) {}

    public record Carry(Actor actor, Contact contact, Vec3 displacement) {}

    public enum Result { ACCEPTED, STALE, UNAVAILABLE, BLOCKED, UNSAFE }

    /** Exactly the loaded obstruction data for the requested region, including all relevant occupants. */
    public record Live(List<AABB> solids, List<AABB> hazards, List<Actor> occupants) {
        public Live {
            solids = List.copyOf(solids);
            hazards = List.copyOf(hazards);
            occupants = List.copyOf(occupants);
        }
    }

    @FunctionalInterface
    public interface Space {
        /** The world adapter preflights blocks, entity query halos and bounds before reading anything. */
        Optional<Live> loaded(AABB region);
    }

    public static final class Proposal {
        private final Frame before;
        private final Frame after;
        private final Result result;
        private final List<Carry> carries;

        private Proposal(Frame before, Frame after, Result result, List<Carry> carries) {
            this.before = before;
            this.after = after;
            this.result = result;
            this.carries = List.copyOf(carries);
        }

        public Frame before() { return before; }
        public Frame after() { return after; }
        public Result result() { return result; }
        public List<Carry> carries() { return carries; }
    }

    private record Rider(Actor actor, Contact contact) {}

    private final Route route;
    private final List<Triangle> local;
    private final TriangleMesh baked;
    private final AABB localBounds;
    private final double radius;
    private Frame accepted;

    RilgarLift(Route route, List<Triangle> local, State initial, TriangleMesh baked) {
        this.route = route;
        this.local = List.copyOf(local);
        this.baked = baked;
        localBounds = bounds(local);
        radius = local.stream().flatMap(face -> java.util.stream.Stream.of(face.a(), face.b(), face.c()))
                .mapToDouble(Vec3::horizontalDistance).max().orElseThrow();
        accepted = frame(0, initial);
    }

    public Frame accepted() {
        return accepted;
    }

    /** Client-side geometry for a complete authoritative frame; it does not advance or predict the task. */
    public static Frame receivedFrame(Definition verified, long revision, State task) {
        if (revision < 0) throw new IllegalArgumentException("Invalid class-877 revision");
        return frame(verified.route(), verified.triangles(), revision, task);
    }

    public AABB acceptedBounds() {
        return accepted.bounds;
    }

    public Optional<Contact> contact(Frame frame, Actor actor) {
        if (accepted != frame || !actor.eligible || !actor.grounded || actor.staticFooting
                || baked.overlaps(actor.body) || TriangleMovement.supported(baked, actor.body, SUPPORT)) {
            return Optional.empty();
        }
        return support(frame, actor.body).flatMap(hit -> contactPoint(frame.triangles.get(hit.triangleId()),
                        actor.body.move(0, -SUPPORT * hit.fraction(), 0))
                .map(point -> new Contact(frame, hit.triangleId(), frame.pose.localPoint(point),
                        frame.pose.localPoint(actor.feet))));
    }

    /**
     * Actors must have been captured from the loaded level at {@code expected}. Callers are players;
     * the same roster may include eligible non-player riders. No geometry is published by this method.
     */
    public Proposal propose(Frame expected, List<Actor> actors, List<UUID> callers, Space space) {
        if (expected != accepted) return hold(Result.STALE);
        var riders = new ArrayList<Rider>();
        for (Actor actor : actors) {
            contact(expected, actor).ifPresent(contact -> riders.add(new Rider(actor, contact)));
        }
        var input = actors.stream().filter(a -> a.eligible && callers.contains(a.id))
                .map(a -> input(a, expected, riders.stream().anyMatch(r -> r.actor.id.equals(a.id))))
                .filter(i -> i.onThisDeck() || route.call(i, expected.task.up()))
                .min(Comparator.<Input, Boolean>comparing(i -> !i.onThisDeck()).thenComparingDouble(Input::distance))
                .orElse(new Input(Vec3.ZERO, Double.POSITIVE_INFINITY, false, false));
        State task = RilgarLiftMotion.advance(route, expected.task, input);
        Frame after = task.progress() == expected.task.progress()
                ? new Frame(expected.revision, task, expected.pose, expected.triangles, expected.deck, expected.bounds)
                : frame(Math.incrementExact(expected.revision), task);
        var path = new Path(expected, after);
        AABB region = path.envelope(localBounds, radius);
        for (Rider rider : riders) {
            region = region.minmax(path.riderEnvelope(rider));
        }
        var loaded = space.loaded(region.inflate(SUPPORT));
        if (loaded.isEmpty()) return hold(Result.UNAVAILABLE);
        Live live = loaded.get();
        var obstacles = new ArrayList<>(live.solids);
        for (Actor occupant : live.occupants) {
            if (riders.stream().noneMatch(r -> r.actor.id.equals(occupant.id))) obstacles.add(occupant.body);
        }
        // The class-877 task scripts passage through baked shaft faces. The hull still sweeps live
        // shapes and non-carried occupants. The baked shaft remains in every rider collision query.
        if (!path.clearHull(obstacles, 0, 1, SUBDIVISIONS)) return hold(Result.BLOCKED);
        var carries = new ArrayList<Carry>();
        for (Rider rider : riders) {
            Vec3 delta = path.displacement(rider, 1);
            if (!path.clearRider(rider, live, obstacles, 0, 1, SUBDIVISIONS)
                    || support(after, rider.actor.body.move(delta)).isEmpty()) return hold(Result.UNSAFE);
            for (Carry other : carries) {
                if (!path.clearPair(rider, new Rider(other.actor, other.contact), 0, 1, SUBDIVISIONS)) {
                    return hold(Result.UNSAFE);
                }
            }
            carries.add(new Carry(rider.actor, rider.contact, delta));
        }
        return new Proposal(expected, after, Result.ACCEPTED, carries);
    }

    /** Owning thread only, after validating unchanged world/actor starts, in the same commit as the carries. */
    public boolean commit(Proposal proposal) {
        if (proposal.before != accepted || proposal.result != Result.ACCEPTED) return false;
        accepted = proposal.after;
        return true;
    }

    private Proposal hold(Result result) {
        return new Proposal(accepted, accepted, result, List.of());
    }

    private static Input input(Actor actor, Frame frame, boolean contact) {
        return new Input(actor.feet, actor.feet.subtract(frame.pose.pivot()).horizontalDistance(),
                actor.grounded, contact);
    }

    private static Optional<TriangleMesh.Contact> support(Frame frame, AABB body) {
        return frame.deck.sweep(body, new Vec3(0, -SUPPORT, 0)).contact().filter(hit -> hit.normal().y > 0);
    }

    private Frame frame(long revision, State task) {
        return frame(route, local, revision, task);
    }

    private static Frame frame(Route route, List<Triangle> local, long revision, State task) {
        Pose pose = route.pose(task.progress());
        var triangles = triangles(local, pose);
        return new Frame(revision, task, pose, triangles, new TriangleMesh(triangles), bounds(triangles));
    }

    private static List<Triangle> triangles(List<Triangle> local, Pose pose) {
        return local.stream().map(t ->
                new Triangle(pose.worldPoint(t.a()), pose.worldPoint(t.b()), pose.worldPoint(t.c()))).toList();
    }

    private static AABB bounds(List<Triangle> triangles) {
        return triangles.stream().map(t -> new AABB(t.a(), t.b()).minmax(new AABB(t.c(), t.c())))
                .reduce(AABB::minmax).orElseThrow();
    }

    private static Optional<Vec3> contactPoint(Triangle triangle, AABB body) {
        List<Vec3> polygon = List.of(triangle.a(), triangle.b(), triangle.c());
        // Guard rounding at the swept contact plane only; this does not change overlap or support.
        AABB rounded = body.inflate(1e-8);
        for (Axis axis : Axis.values()) {
            polygon = clipFace(polygon, axis, rounded.min(axis), 1);
            polygon = clipFace(polygon, axis, rounded.max(axis), -1);
            if (polygon.isEmpty()) return Optional.empty();
        }
        return Optional.of(polygon.stream().reduce(Vec3.ZERO, Vec3::add).scale(1.0 / polygon.size()));
    }

    private static List<Vec3> clipFace(List<Vec3> points, Axis axis, double plane, int sign) {
        if (points.isEmpty()) return points;
        var result = new ArrayList<Vec3>();
        Vec3 before = points.getLast();
        for (Vec3 current : points) {
            double a = sign * (before.get(axis) - plane), b = sign * (current.get(axis) - plane);
            if ((a < 0) != (b < 0)) result.add(before.lerp(current, a / (a - b)));
            if (b >= 0) result.add(current);
            before = current;
        }
        return result;
    }

    private static boolean inside(TriangleMesh mesh, Vec3 point, double length) {
        Vec3 ray = new Vec3(1, .213, .347);
        Vec3 end = point.add(ray.scale(length));
        int hits = 0;
        for (int face = 0; face < mesh.size(); face++) {
            var hit = mesh.clip(point, end);
            if (hit.isEmpty()) break;
            hits++;
            point = hit.get().point().add(ray.scale(1e-6));
        }
        return (hits & 1) != 0;
    }

    private final class Path {
        final Frame before;
        final Frame after;
        final double turn;
        final double height;

        Path(Frame before, Frame after) {
            this.before = before;
            this.after = after;
            turn = (double) route.unwrappedYaw(after.task.progress()) - route.unwrappedYaw(before.task.progress());
            height = Math.abs(after.pose.pivot().y - before.pose.pivot().y);
        }

        Pose at(double t) {
            if (t == 0) return before.pose;
            if (t == 1) return after.pose;
            return new Pose(before.pose.pivot().lerp(after.pose.pivot(), t), before.pose.yaw() + turn * t);
        }

        AABB envelope(AABB localBounds, double radius) {
            Vec3 a = before.pose.pivot(), b = after.pose.pivot();
            return new AABB(a.x - radius, Math.min(a.y, b.y) + localBounds.minY, a.z - radius,
                    a.x + radius, Math.max(a.y, b.y) + localBounds.maxY, a.z + radius);
        }

        Vec3 displacement(Rider rider, double t) {
            if (t == 0 || before.pose == after.pose) return Vec3.ZERO;
            Vec3 anchor = rider.contact.localFeet;
            return at(t).worldPoint(anchor).subtract(before.pose.worldPoint(anchor));
        }

        AABB riderEnvelope(Rider rider) {
            double mid = .5;
            return rider.actor.body.move(displacement(rider, mid))
                    .inflate(horizontalError(rider, mid), height * mid, horizontalError(rider, mid));
        }

        private double horizontalError(Rider rider, double halfSpan) {
            return rider.contact.localFeet.horizontalDistance() * Math.abs(turn) * halfSpan;
        }

        boolean clearHull(List<AABB> obstacles, double lo, double hi, int budget) {
            if (obstacles.isEmpty()) return true;
            double mid = (lo + hi) * .5, half = (hi - lo) * .5;
            var triangles = triangles(local, at(mid));
            AABB bounds = bounds(triangles);
            double xz = radius * Math.abs(turn) * half;
            double y = height * half;
            var possible = obstacles.stream().filter(box -> bounds.intersects(box.inflate(xz, y, xz))).toList();
            if (possible.isEmpty()) return true;
            var deck = new TriangleMesh(triangles);
            double rayLength = bounds.getSize() * 4 + 1;
            for (AABB box : possible) {
                if (deck.overlaps(box) || bounds.contains(box.getCenter()) && inside(deck, box.getCenter(), rayLength)) {
                    return false;
                }
            }
            if (possible.stream().noneMatch(box -> deck.overlaps(box.inflate(xz, y, xz)))) return true;
            return budget > 0 && clearHull(possible, lo, mid, budget - 1) && clearHull(possible, mid, hi, budget - 1);
        }

        boolean clearRider(Rider rider, Live live, List<AABB> obstacles, double lo, double hi, int budget) {
            double mid = (lo + hi) * .5, half = (hi - lo) * .5;
            AABB body = rider.actor.body.move(displacement(rider, mid));
            double error = horizontalError(rider, half);
            AABB envelope = body.inflate(error, height * half, error);
            var deck = before.pose == after.pose ? before.deck : new TriangleMesh(triangles(local, at(mid)));
            double relative = error + radius * Math.abs(turn) * half;
            if (baked.overlaps(body) || deck.overlaps(body) || obstacles.stream().anyMatch(body::intersects)
                    || live.hazards.stream().anyMatch(body::intersects)) return false;
            if (!baked.overlaps(envelope) && !deck.overlaps(body.inflate(relative, 0, relative))
                    && obstacles.stream().noneMatch(envelope::intersects) && live.hazards.stream().noneMatch(envelope::intersects)) {
                return true;
            }
            return budget > 0 && clearRider(rider, live, obstacles, lo, mid, budget - 1)
                    && clearRider(rider, live, obstacles, mid, hi, budget - 1);
        }

        boolean clearPair(Rider one, Rider other, double lo, double hi, int budget) {
            double mid = (lo + hi) * .5, half = (hi - lo) * .5;
            var a = one.actor.body.move(displacement(one, mid));
            var b = other.actor.body.move(displacement(other, mid));
            double error = (one.contact.localFeet.subtract(other.contact.localFeet)).horizontalDistance()
                    * Math.abs(turn) * half;
            if (a.intersects(b)) return false;
            if (!a.inflate(error, 0, error).intersects(b)) return true;
            return budget > 0 && clearPair(one, other, lo, mid, budget - 1) && clearPair(one, other, mid, hi, budget - 1);
        }
    }
}
