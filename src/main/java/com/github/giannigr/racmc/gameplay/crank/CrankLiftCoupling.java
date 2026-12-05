package com.github.giannigr.racmc.gameplay.crank;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CrankLiftSource;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CrankLiftSource.Candidate;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CrankLiftSource.Identity;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberSpec;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec.Extent;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec.Point;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/** Source-staged class-434 command and clearance contract. The caller retains all live ownership. */
public final class CrankLiftCoupling {
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final double RETURN_PER_ORIGINAL_SECOND = 0.5;

    /** Verification of the placed, frozen animation and its joint track is independent of collision fit. */
    public record JointPathKey(Identity source, int sequence, int joint, String pathSha256) {
        public JointPathKey {
            Objects.requireNonNull(source);
            requireDigest(pathSha256);
        }
    }

    public record LoadedArea(Extent sourceArea, String transformSha256, String collisionSha256) {
        public LoadedArea {
            Objects.requireNonNull(sourceArea);
            requireDigest(transformSha256);
            requireDigest(collisionSha256);
        }
    }

    /** The deck proof identifies the fitted hull and sweep, including geometry beyond the pivot. */
    public record FitKey(JointPathKey path, LoadedArea loadedArea, Extent deckSweep, String deckFitSha256) {
        public FitKey {
            Objects.requireNonNull(path);
            Objects.requireNonNull(loadedArea);
            Objects.requireNonNull(deckSweep);
            requireDigest(deckFitSha256);
        }
    }

    /** The fitted instance supplies the joint trajectory; the contract does not interpolate it. */
    @FunctionalInterface
    public interface JointSampler {
        Optional<Point> sample(double animationTime);
    }

    public record JointPath(JointPathKey key, JointSampler sampler) {
        public JointPath {
            Objects.requireNonNull(key);
            Objects.requireNonNull(sampler);
        }
    }

    /** Coordinates, including actor feet, are expressed in the verified fit's source space. */
    public record Grip(UUID operator, double progress, Point fromFeet, Point desiredFeet) {
        public Grip {
            Objects.requireNonNull(operator);
            normalized(progress);
            Objects.requireNonNull(fromFeet);
            Objects.requireNonNull(desiredFeet);
        }
    }

    /** A support observation from the current owner, including the native movement group. */
    public record Rider(UUID actor, MemberSpec ground, int movementGroup, Point feet) {
        public Rider {
            Objects.requireNonNull(actor);
            Objects.requireNonNull(ground);
            Objects.requireNonNull(feet);
            if (movementGroup < 0) throw new IllegalArgumentException("Invalid movement group");
        }

        private boolean eligible() {
            return movementGroup < 2 || movementGroup == 9 || movementGroup == 0x0c;
        }
    }

    public record Frame(Optional<Grip> heldCrank, Optional<Rider> groundContact, double elapsedOriginalSeconds) {
        public Frame {
            Objects.requireNonNull(heldCrank);
            Objects.requireNonNull(groundContact);
            if (!Double.isFinite(elapsedOriginalSeconds) || elapsedOriginalSeconds < 0) {
                throw new IllegalArgumentException("Invalid elapsed original seconds");
            }
        }
    }

    public enum Phase { FOLLOW, RETURNING }
    public enum Result { UNCHANGED, REJECTED, COMMITTED }

    /** A command poses frozen sequence 1 and positions the carried Moby at its joint 0. */
    public record Pose(double progress, double angleRadians, double animationTime, Point carriedPivot) {
        public Pose {
            normalized(progress);
            normalized(animationTime);
            if (!Double.isFinite(angleRadians)) throw new IllegalArgumentException("Invalid crank angle");
            Objects.requireNonNull(carriedPivot);
        }
    }

    /** The owner advances revision for changes to fit, load, obstruction, support, or any participant. */
    public record Snapshot(FitKey fit, UUID ownerLease, long revision, Phase phase, Pose pose) {
        public Snapshot {
            Objects.requireNonNull(fit);
            Objects.requireNonNull(ownerLease);
            Objects.requireNonNull(phase);
            Objects.requireNonNull(pose);
            if (revision < 0) throw new IllegalArgumentException("Invalid owner revision");
        }
    }

    public record Sweep(Snapshot expected, Pose proposed, JointSampler joint,
                         Optional<Grip> grip, Optional<Rider> rider) {}

    @FunctionalInterface
    public interface CheckedSweep {
        /**
         * Check the directed interval from expected pose to proposed pose against current loaded
         * collision, including the deck and applicable actor sweeps. Verify grip and rider contact
         * (including support) even on a stationary step. Return one position per actor satisfying
         * all of that actor's applicable checks. This check is read-only and loaded-only.
         */
        Optional<Map<UUID, Point>> check(Sweep sweep);
    }

    public record CollisionFit(FitKey key, CheckedSweep sweep) {
        public CollisionFit {
            Objects.requireNonNull(key);
            Objects.requireNonNull(sweep);
        }
    }

    public record Change(Snapshot next, Map<UUID, Point> acceptedFeet) {
        public Change { acceptedFeet = Map.copyOf(acceptedFeet); }
    }

    @FunctionalInterface
    public interface CurrentOwner {
        /**
         * Atomically compare fit, lease and ordered observation (including the revision covering
         * clearance and participants). Apply crank, animation, carried pivot and actor feet as
         * one change. A failed comparison leaves every value unchanged.
         */
        boolean replaceIfCurrent(Snapshot expected, Change accepted);
    }

    private final JointPath joint;
    private final CollisionFit fit;

    private CrankLiftCoupling(JointPath joint, CollisionFit fit) {
        this.joint = joint;
        this.fit = fit;
    }

    /** Only matching, independently supplied path and loaded collision evidence can stage a command. */
    public static Optional<CrankLiftCoupling> stage(Candidate source, JointPath joint, LoadedArea loadedArea,
                                                  CollisionFit fit) {
        var path = joint.key();
        var bounds = fit.key();
        if (!source.identity().equals(path.source()) || path.sequence() != Rac1CrankLiftSource.SEQUENCE
                || path.joint() != Rac1CrankLiftSource.JOINT || !bounds.path().equals(path)
                || !bounds.loadedArea().equals(loadedArea) || !loadedArea.sourceArea().equals(source.area())
                || !source.area().contains(bounds.deckSweep())) {
            return Optional.empty();
        }
        return Optional.of(new CrankLiftCoupling(joint, fit));
    }

    /**
     * Snapshot an observed source phase and pose for the current lease. Initial t and progress
     * are separate inputs: the native startup poses frame zero before following the crank.
     */
    public Optional<Snapshot> observe(UUID ownerLease, long revision, Phase phase, double progress, double t) {
        normalized(progress);
        return pose(progress, t).map(pose -> new Snapshot(fit.key(), ownerLease, revision, phase, pose));
    }

    public Result transact(Snapshot expected, Frame frame, CurrentOwner owner) {
        if (!fit.key().equals(expected.fit()) || expected.revision() == Long.MAX_VALUE) return Result.REJECTED;
        var previous = expected.pose();
        var carried = joint.key().source().carried().member();
        var rider = frame.groundContact().filter(contact -> contact.ground().equals(carried));
        var grip = frame.heldCrank();
        var phase = expected.phase();
        double progress = previous.progress();
        double t = previous.animationTime();
        if (grip.isPresent()) {
            phase = Phase.FOLLOW;
            progress = grip.orElseThrow().progress();
            t = 1 - progress;
        } else if (phase == Phase.RETURNING) {
            t = Math.min(t + frame.elapsedOriginalSeconds() * RETURN_PER_ORIGINAL_SECOND, 1);
            progress = 1 - t;
        } else if (progress != 1
                || (joint.key().source().inhibitSelfReturnWord() == 0 && rider.filter(Rider::eligible).isPresent())) {
            // Native state 1 only arms return; t advances on a subsequent state-2 update.
            phase = Phase.RETURNING;
        }
        if (phase == expected.phase() && progress == previous.progress() && t == previous.animationTime()
                && grip.isEmpty()) return Result.UNCHANGED;

        var area = fit.key().loadedArea().sourceArea();
        if (grip.filter(value -> !area.contains(value.fromFeet()) || !area.contains(value.desiredFeet())).isPresent()
                || rider.filter(value -> !area.contains(value.feet())).isPresent()) return Result.REJECTED;
        var proposed = pose(progress, t);
        if (proposed.isEmpty() || pose(previous.progress(), previous.animationTime()).filter(previous::equals).isEmpty()) {
            return Result.REJECTED;
        }
        var next = new Snapshot(fit.key(), expected.ownerLease(), expected.revision() + 1, phase, proposed.orElseThrow());
        var accepted = fit.sweep().check(new Sweep(expected, next.pose(), this::sample, grip, rider))
                .map(Map::copyOf);
        var actors = new HashSet<UUID>();
        grip.ifPresent(value -> actors.add(value.operator()));
        rider.ifPresent(value -> actors.add(value.actor()));
        if (accepted.isEmpty()) return Result.REJECTED;
        var feet = accepted.orElseThrow();
        if (!actors.equals(feet.keySet()) || !feet.values().stream().allMatch(area::contains)) return Result.REJECTED;
        return owner.replaceIfCurrent(expected, new Change(next, feet))
                ? Result.COMMITTED : Result.REJECTED;
    }

    private Optional<Pose> pose(double progress, double t) {
        return sample(t).map(point -> new Pose(progress, progress * joint.key().source().turns() * Math.TAU, t, point));
    }

    private Optional<Point> sample(double t) {
        normalized(t);
        return joint.sampler().sample(t).filter(fit.key().deckSweep()::contains);
    }

    private static void normalized(double value) {
        if (!Double.isFinite(value) || value < 0 || value > 1) {
            throw new IllegalArgumentException("Expected normalized crank progress or animation time");
        }
    }

    private static void requireDigest(String digest) {
        if (!SHA256.matcher(digest).matches()) throw new IllegalArgumentException("Expected SHA-256 identity");
    }
}
