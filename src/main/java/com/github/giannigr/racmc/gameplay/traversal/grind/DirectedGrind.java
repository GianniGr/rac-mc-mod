package com.github.giannigr.racmc.gameplay.traversal.grind;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.mechanism.MechanismBox;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformSweep;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CollisionProfile.Transform;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Point;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1GrindPathSource.Archive;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1GrindPathSource.Key;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1GrindPathSource.Table;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.IntPredicate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Fixed-forward state 0x28 travel (ReRAC ae1e343, hero/boots.rs; Oltanis14 rail 2 in
 * tests/hero/hero_boots_grind.rs). One controller per admitted collision visit, on its owning server thread.
 * The owner supplies fitted geometry evidence and commits checked moves against its current world.
 */
public final class DirectedGrind {
    public static final int GRIND_BOOTS = 29;
    private static final double HALF_WIDTH = .6F * .5;
    private static final double HEIGHT = 1.8F;

    public enum Approach { GROUND, FALLING, DESCENDING_JUMP, INELIGIBLE }

    /** Explicit binding for one proven fixed-direction row. Only the vertical feet offset is in world blocks. */
    public record Fit(Key key, List<Point> mounts, double mountRadius, double feetOffset, double maxStep) {
        public Fit {
            Objects.requireNonNull(key);
            mounts = List.copyOf(mounts);
            if (mounts.isEmpty() || !Double.isFinite(mountRadius) || mountRadius <= 0
                    || !Double.isFinite(feetOffset) || !Double.isFinite(maxStep) || maxStep <= 0) {
                throw new IllegalArgumentException("Invalid directed grind fit");
            }
        }
    }

    /**
     * The owner is the actual rider identity, compared by reference. travelAvailable is the live verdict
     * for the rider's pose/state, lockout and all competing movement owners outside this controller. Approach
     * comes from the owner's observed movement state (including jump phase), never a client entry request.
     */
    public record Rider(Object owner, Vec3 feet, AABB body, IntPredicate ownsItem, boolean travelAvailable) {
        public Rider {
            Objects.requireNonNull(owner);
            Objects.requireNonNull(feet);
            Objects.requireNonNull(body);
            Objects.requireNonNull(ownsItem);
        }
    }

    public interface Space {
        /**
         * Snapshot of this admitted visit for the entire query area. Empty if any portion lacks loaded
         * block/entity data, is unsafe (e.g. fluid/hazard), or belongs to a different profile/mesh.
         * rider is null during fitting and otherwise the only occupant to exclude.
         */
        Optional<Volume> observe(Key key, Object rider, AABB area);

        /** The fitted rail supports this entire piece in this visit, including when displacement is zero. */
        boolean railSupports(Key key, int segment, AABB body, Vec3 displacement);
    }

    public record Volume(List<VoxelShape> blocks, List<MechanismBox> pieces, List<TriangleMesh.Placed> moving,
                         List<AABB> occupied) {
        public Volume {
            blocks = List.copyOf(blocks);
            pieces = List.copyOf(pieces);
            moving = List.copyOf(moving);
            occupied = List.copyOf(occupied);
        }
    }

    /** Endpoints in traversal order. On release the final tangent and native velocity are both present. */
    public record Move(Key key, Vec3 from, List<Vec3> endpoints, Optional<Release> release) {
        public Move { endpoints = List.copyOf(endpoints); }
    }

    public record Release(Vec3 tangent, Vec3 velocity) {}

    @FunctionalInterface
    public interface Commit {
        /**
         * Apply the checked batch on the owning thread, or return false with the rider unchanged.
         * Don't use a single move from the first to the last endpoint or reenter the controller.
         */
        boolean apply(Object owner, Move move);
    }

    private record Ride(DirectedGrindRoute route, DirectedGrindRoute.Cursor cursor) {}

    private final Archive archive;
    private final OriginalCollisionProfile profile;
    private final Transform transform;
    private final TriangleMesh mesh;
    private final BooleanSupplier admitted;
    private final Space space;
    private final Map<Key, DirectedGrindRoute> routes = new HashMap<>();
    private final Map<Object, Ride> rides = new IdentityHashMap<>();
    private boolean retired;

    public DirectedGrind(Archive archive, OriginalCollisionProfile profile, Transform transform, TriangleMesh mesh,
                         BooleanSupplier admitted, Space space) {
        this.archive = Objects.requireNonNull(archive);
        this.profile = Objects.requireNonNull(profile);
        this.transform = Objects.requireNonNull(transform);
        this.mesh = Objects.requireNonNull(mesh);
        this.admitted = Objects.requireNonNull(admitted);
        this.space = Objects.requireNonNull(space);
    }

    /** Explicit opt-in; a decoded table by itself cannot add a route. Failed fits can be retried. */
    public boolean fit(Table table, Fit fit) {
        if (!current() || !archive.equals(table.archive()) || !archive.equals(fit.key().archive())
                || routes.containsKey(fit.key())) return false;
        int index = fit.key().index();
        if (index < 0 || index >= table.paths().size()) return false;
        var path = table.paths().get(index);
        if (!path.key().equals(fit.key())) return false;
        var route = DirectedGrindRoute.from(path, transform, fit);
        if (route == null) return false;
        for (int i = 0; i < route.segments().size(); i++) {
            var segment = route.segments().get(i);
            if (!railClear(route, i, null, segment.from(), segment.to())) return false;
        }
        var last = route.segments().getLast();
        if (!path.closed() && !clear(fit.key(), null, bodyAt(last.to()), last.perSourceUnit().scale(fit.maxStep()))) {
            return false;
        }
        if (!current()) return false;
        routes.put(fit.key(), route);
        return true;
    }

    public boolean enter(Key key, Rider rider, Approach approach, Commit commit) {
        if (!current() || !qualified(rider) || approach == Approach.INELIGIBLE || rides.containsKey(rider.owner())) {
            return false;
        }
        var route = routes.get(key);
        if (route == null) return false;
        var cursor = route.contact(rider.feet(), Objects.requireNonNull(approach));
        if (cursor == null) return false;
        var feet = route.at(cursor);
        if (!clear(key, rider.owner(), rider.body(), feet.subtract(rider.feet()))
                || !space.railSupports(key, cursor.segment(), bodyAt(feet), Vec3.ZERO)) return false;
        var move = new Move(key, rider.feet(), List.of(feet), Optional.empty());
        if (!accept(rider, move, commit)) return false;
        rides.put(rider.owner(), new Ride(route, cursor));
        return true;
    }

    /** Advance by a positive caller-fitted number of source units for one movement tick. */
    public boolean step(Rider rider, double distance, Commit commit) {
        if (!current()) return false;
        var ride = rides.get(rider.owner());
        if (ride == null) return false;
        var route = ride.route();
        var cursor = ride.cursor();
        var feet = route.at(cursor);
        if (!qualified(rider) || !TriangleMovement.reaches(rider.feet(), feet)) {
            leave(rider.owner());
            return false;
        }
        if (!(distance > 0 && distance <= route.fit().maxStep())) return false;
        double remaining = distance;
        var endpoints = new ArrayList<Vec3>();
        Optional<Release> release = Optional.empty();
        Key key = route.source().key();
        while (remaining > 0) {
            int index = cursor.segment();
            var segment = route.segments().get(index);
            double available = segment.chord() - cursor.distance();
            double advance = Math.min(remaining, available);
            double end = advance == available ? segment.chord() : cursor.distance() + advance;
            if (end <= cursor.distance()) return false;
            var target = segment.at(end);
            if (!railClear(route, index, rider.owner(), feet, target)) return false;
            endpoints.add(target);
            remaining -= advance;
            cursor = route.forward(index, end);
            feet = target;
            if (cursor.segment() == route.segments().size()) {
                var velocity = segment.perSourceUnit().scale(distance);
                if (!clear(key, rider.owner(), bodyAt(feet), velocity)) return false;
                var heading = segment.to().subtract(segment.from());
                release = Optional.of(new Release(heading.scale(1 / heading.length()), velocity));
                break;
            }
        }
        var move = new Move(key, rider.feet(), endpoints, release);
        if (!accept(rider, move, commit)) return false;
        if (release.isPresent()) leave(rider.owner());
        else rides.put(rider.owner(), new Ride(route, cursor));
        return true;
    }

    public boolean ownsTravel(Object owner) { return current() && rides.containsKey(owner); }

    public void leave(Object owner) { rides.remove(owner); }

    public void retire() {
        retired = true;
        routes.clear();
        rides.clear();
    }

    private boolean accept(Rider rider, Move move, Commit commit) {
        return current() && commit.apply(rider.owner(), move) && current();
    }

    private boolean current() {
        if (!retired && !admitted.getAsBoolean()) retire();
        return !retired;
    }

    private static boolean qualified(Rider rider) {
        if (!rider.travelAvailable() || !rider.ownsItem().test(GRIND_BOOTS)
                || !DirectedGrindRoute.bounded(rider.feet())) return false;
        var fitted = bodyAt(rider.feet());
        return TriangleMovement.reaches(rider.body().getMinPosition(), fitted.getMinPosition())
                && TriangleMovement.reaches(rider.body().getMaxPosition(), fitted.getMaxPosition());
    }

    private static AABB bodyAt(Vec3 feet) {
        return new AABB(feet.x - HALF_WIDTH, feet.y, feet.z - HALF_WIDTH,
                feet.x + HALF_WIDTH, feet.y + HEIGHT, feet.z + HALF_WIDTH);
    }

    private boolean railClear(DirectedGrindRoute route, int segment, Object rider, Vec3 from, Vec3 to) {
        var body = bodyAt(from);
        var delta = to.subtract(from);
        var key = route.source().key();
        return clear(key, rider, body, delta) && space.railSupports(key, segment, body, delta);
    }

    private boolean clear(Key key, Object rider, AABB body, Vec3 delta) {
        var area = body.expandTowards(delta).inflate(.001);
        if (!profile.footprint().contains(area)) return false;
        var volume = space.observe(key, rider, area).orElse(null);
        if (volume == null) return false;
        if (TriangleMovement.blocksSweep(mesh, body, delta)
                || volume.pieces().stream().anyMatch(piece -> piece.sweep(body, delta) < 1)
                || volume.moving().stream().anyMatch(top -> {
                    var sweep = top.sweep(body, delta);
                    return sweep.embedded() || sweep.contact().isPresent();
                })
                || volume.occupied().stream().anyMatch(box -> PlatformSweep.hits(body, delta, box))
                || volume.blocks().stream().flatMap(shape -> shape.toAabbs().stream())
                        .anyMatch(box -> PlatformSweep.hits(body, delta, box))) return false;
        var nativeShapes = new ArrayList<>(volume.blocks());
        volume.occupied().forEach(box -> nativeShapes.add(Shapes.create(box)));
        return TriangleMovement.reaches(TriangleMovement.resolve(mesh, volume.pieces(), volume.moving(),
                body, delta, nativeShapes, false, 0).displacement(), delta);
    }
}
