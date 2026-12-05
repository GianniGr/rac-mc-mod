package com.github.giannigr.racmc.levels.rac1.aridia;

import com.github.giannigr.racmc.games.rac1.asset.level.AridiaTowerLiftGeometry;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformSweep;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisMeshContacts;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Unregistered proposal adapter for the verified, kinematic NTSC row-564 hull. */
public final class AridiaTowerPose {
    private static final Vec3 SOLE = new Vec3(0, -.0025, 0);

    public record Occupant(UUID id, AABB body, boolean grounded, boolean carryEligible) {}

    /** The observed body point must belong to this occupant in the same loaded snapshot. */
    public record BrakeSample(UUID actor, Vec3 bodyPoint) {}

    /**
     * The owner thread must supply complete loaded coverage of the proposed sweep: supplemental
     * native solids, native hazard volumes, edited solid shapes and hazards, and all colliding bodies.
     * Use the two prepared meshes by identity, not the public movement mesh with appended conveyor
     * caps. Missing or conflicting geometry must make the snapshot unavailable.
     */
    public record Loaded(TriangleMesh baked, TriangleMesh supplementalNative, AABB coverage,
                         List<AABB> nativeHazards, List<AABB> edits,
                         List<AABB> editHazards, List<Occupant> occupants) {
        public Loaded {
            Objects.requireNonNull(supplementalNative);
            Objects.requireNonNull(coverage);
            nativeHazards = List.copyOf(nativeHazards);
            edits = List.copyOf(edits);
            editHazards = List.copyOf(editHazards);
            occupants = List.copyOf(occupants);
        }

        boolean matchesPrepared(TriangleMesh preparedBaked, TriangleMesh preparedSupplemental) {
            return baked == preparedBaked && supplementalNative == preparedSupplemental;
        }
    }

    public static final class Frame {
        private final AridiaTowerLiftGeometry geometry;
        private final AridiaTowerLiftMotion motion;
        private final long revision;
        private final TriangleMesh posedHull;

        private Frame(AridiaTowerLiftGeometry geometry, AridiaTowerLiftMotion motion, long revision) {
            this.geometry = geometry;
            this.motion = motion;
            this.revision = revision;
            this.posedHull = new TriangleMesh(geometry.posedFaces(motion.top()));
        }

        public AridiaTowerLiftMotion motion() { return motion; }

        /** Build the shared read-only view after this frame and its carries are accepted. */
        public MovingTriangleViews.Surface surface(long generation) {
            return new MovingTriangleViews.Surface(new MovingTriangleViews.Identity(AridiaTowerLift.PLACEMENT,
                    generation, revision), geometry.localBounds().move(motion.top()), posedHull);
        }
    }

    public record Carry(Occupant start, Vec3 delta) {}

    /** Publish only after revalidating the predecessor, loaded data and body starts on the owner thread. */
    public record Proposal(Frame before, Frame after, List<Carry> carries) {
        public Proposal {
            carries = List.copyOf(carries);
        }
    }

    private final AridiaTowerLiftGeometry geometry;

    public AridiaTowerPose(AridiaTowerLiftGeometry geometry) {
        this.geometry = Objects.requireNonNull(geometry);
    }

    public Frame initial() {
        return new Frame(geometry, AridiaTowerLiftMotion.initial(), 0);
    }

    /** A conservative loaded-query envelope; box bounds are for coverage only, never deck collision. */
    public AABB queryBounds(Frame accepted) {
        return geometry.localBounds().move(accepted.motion.top()).inflate(2, 2.5, 2);
    }

    public Optional<Proposal> propose(Frame accepted, Loaded loaded, boolean oppositeDockRequested,
                                      Optional<BrakeSample> brakeSample) {
        if (accepted.geometry != geometry || loaded == null
                || !loaded.matchesPrepared(geometry.baked(), geometry.supplemental())
                || !covers(loaded.coverage(), queryBounds(accepted))) return Optional.empty();
        var pivot = accepted.motion.top();
        var riders = new ArrayList<Occupant>();
        var ids = new HashSet<UUID>();
        for (var body : loaded.occupants()) {
            if (!ids.add(body.id())) return Optional.empty();
            if (ownsSole(geometry.hull(), pivot, body, loaded)) {
                riders.add(body);
            }
        }

        boolean brakeBelow = accepted.motion.phase() == AridiaTowerLiftMotion.Phase.DESCENDING
                && brakeSample.filter(sample -> shouldBrake(geometry.brakeCylinder(), pivot, sample, loaded.occupants()))
                        .isPresent();
        var motion = accepted.motion.propose(riders.isEmpty() ? OptionalInt.empty()
                : OptionalInt.of(AridiaTowerLift.PLACEMENT), oppositeDockRequested, brakeBelow);
        if (motion.equals(accepted.motion)) return Optional.empty();
        var delta = motion.top().subtract(pivot);
        // The source scripts this exact hull through the baked shaft. Baked faces remain
        // in every rider query. Only the kinematic hull has no baked-world veto.
        var hullSweep = geometry.localBounds().move(pivot).expandTowards(delta);
        if (!loaded.supplementalNative().nearby(hullSweep).triangleIds().isEmpty()
                || loaded.edits().stream().anyMatch(edit -> hullBlocks(geometry.hull(), edit.move(pivot.reverse()), delta))
                || loaded.occupants().stream().filter(body -> !riders.contains(body))
                        .anyMatch(body -> hullBlocks(geometry.hull(), body.body().move(pivot.reverse()), delta))) {
            return Optional.empty();
        }

        var carries = new ArrayList<Carry>();
        for (var rider : riders) {
            if (!riderClear(geometry.hull(), pivot, rider, delta, loaded, riders)) return Optional.empty();
            if (delta.lengthSqr() != 0) carries.add(new Carry(rider, delta));
        }
        return Optional.of(new Proposal(accepted, new Frame(geometry, motion, accepted.revision + 1), carries));
    }

    static boolean ownsSole(TriangleMesh hull, Vec3 pivot, Occupant occupant, Loaded loaded) {
        var body = occupant.body();
        return occupant.grounded() && occupant.carryEligible() && supported(hull, body.move(pivot.reverse()))
                && !competingSole(loaded.baked(), body) && !competingSole(loaded.supplementalNative(), body)
                && loaded.edits().stream().noneMatch(solid -> PlatformSweep.hits(body, SOLE, solid));
    }

    private static boolean competingSole(TriangleMesh mesh, AABB body) {
        var sweep = mesh.sweep(body, SOLE);
        // Static movement surfaces are two-sided; their stored winding does not disambiguate support.
        return sweep.embedded() || sweep.contact().filter(hit -> hit.normal().y > .5).isPresent();
    }

    static boolean shouldBrake(AridiaTowerLiftGeometry.BrakeCylinder cylinder, Vec3 pivot, BrakeSample sample,
                               List<Occupant> occupants) {
        return cylinder.contains(sample.bodyPoint()) && occupants.stream().anyMatch(occupant ->
                occupant.id().equals(sample.actor()) && occupant.carryEligible()
                        && occupant.body().contains(sample.bodyPoint())
                        && Math.abs(pivot.y - occupant.body().minY - 2) <= 1);
    }

    static boolean riderClear(TriangleMesh hull, Vec3 pivot, Occupant rider, Vec3 delta, Loaded loaded,
                              List<Occupant> riders) {
        var body = rider.body();
        var end = body.move(delta);
        return covers(loaded.coverage(), body.expandTowards(delta).expandTowards(SOLE))
                && clearBody(loaded.baked(), body, delta)
                && clearBody(loaded.supplementalNative(), body, delta)
                // There is no relative motion against the translated deck for a carried body.
                && supported(hull, body.move(pivot.reverse()))
                && supported(hull, end.move(pivot.add(delta).reverse()))
                && loaded.nativeHazards().stream().noneMatch(hazard -> PlatformSweep.hits(body, delta, hazard))
                && loaded.edits().stream().noneMatch(edit -> PlatformSweep.hits(body, delta, edit))
                && loaded.editHazards().stream().noneMatch(hazard -> PlatformSweep.hits(body, delta, hazard))
                && loaded.occupants().stream().filter(other -> !other.id().equals(rider.id())).noneMatch(other ->
                        PlatformSweep.hits(body, riders.contains(other) ? Vec3.ZERO : delta, other.body()));
    }

    public static boolean supported(TriangleMesh mesh, AABB body) {
        var sweep = mesh.sweep(body, SOLE);
        return !sweep.embedded() && sweep.contact().filter(hit -> hit.normal().y > .5).filter(hit -> {
            var face = mesh.triangle(hit.triangleId());
            var normal = face.b().subtract(face.a()).cross(face.c().subtract(face.a()));
            return normal.y > .5 * normal.length();
        }).isPresent();
    }

    static boolean hullBlocks(TriangleMesh hull, AABB obstacle, Vec3 delta) {
        var sweep = hull.sweep(obstacle, delta.reverse());
        if (sweep.embedded() || sweep.contact().isPresent() || hull.overlaps(obstacle.move(delta.reverse()))) {
            return true;
        }
        // Surface sweeps cannot see a stationary body entirely enclosed by the shell.
        // The digest-pinned hull is under two units tall. A center occluded in both
        // vertical directions is conservatively treated as inside, not as clearance.
        var center = obstacle.getCenter();
        return hull.clip(center, center.add(0, 3, 0)).isPresent()
                && hull.clip(center, center.add(0, -3, 0)).isPresent();
    }

    private static boolean clearBody(TriangleMesh baked, AABB body, Vec3 delta) {
        return NovalisMeshContacts.clearSweep(baked, body, delta) && !baked.overlaps(body.move(delta));
    }

    private static boolean covers(AABB coverage, AABB bounds) {
        return coverage.minmax(bounds).equals(coverage);
    }
}
