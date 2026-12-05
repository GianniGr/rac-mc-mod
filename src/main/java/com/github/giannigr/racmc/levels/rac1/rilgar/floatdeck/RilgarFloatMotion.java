package com.github.giannigr.racmc.levels.rac1.rilgar.floatdeck;

import com.github.giannigr.racmc.games.rac1.asset.level.RilgarFloatMedia;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Unattached row-1041 accepted-pose controller. Run it on the owning level thread. */
public final class RilgarFloatMotion {
    public record Pose(Vec3 pivot, Vec3 axisX, Vec3 axisY, Vec3 axisZ) {
        /** The world-column basis for both collision and presentation. */
        public Vec3 world(Vec3 local) {
            return pivot.add(axisX.scale(local.x)).add(axisY.scale(local.y)).add(axisZ.scale(local.z));
        }

        public Vec3 local(Vec3 world) {
            var delta = world.subtract(pivot);
            return new Vec3(delta.dot(axisX), delta.dot(axisY), delta.dot(axisZ));
        }

        /** Maps a vertex from the placed neutral assembly, including the seven child placements. */
        public Vec3 fromNeutral(Pose neutral, Vec3 point) {
            return world(neutral.local(point));
        }
    }

    public record Frame(RilgarFloatClock.State clock, Pose pose, MovingTriangleViews.Surface surface) {}

    public static final class Transition {
        private final Frame before;
        private final Frame after;
        private final List<RilgarFloatClearance.Rider> riders;

        private Transition(Frame before, Frame after, List<RilgarFloatClearance.Rider> riders) {
            this.before = before;
            this.after = after;
            this.riders = riders;
        }

        public Frame before() { return before; }
        public Frame after() { return after; }

        /** Candidate feet only; the owner still checks the swept upright body before committing anything. */
        public Vec3 carriedFeet(Vec3 feet) {
            return after.pose.world(before.pose.local(feet));
        }

        boolean cleared(RilgarFloatClearance.Rider rider) {
            return riders.stream().anyMatch(checked -> checked == rider);
        }
    }

    private final RilgarFloatMedia.Definition definition;
    private final List<Triangle> local;
    private final Pose neutral;
    private final double hullRadius;
    private final MovingTriangleViews.Surface neutralSurface;
    private final MovingTriangleViews.Surface pending;
    private Frame accepted;
    private Transition committing;
    private boolean retired;

    public RilgarFloatMotion(RilgarFloatMedia.Definition definition) {
        if (definition.baked() == null || definition.faces().size() != 140) {
            throw new IllegalArgumentException("Expected the verified float");
        }
        this.definition = definition;
        neutral = pose(0, 0);
        local = definition.faces().stream().map(face -> {
            var t = face.neutral();
            return new Triangle(neutral.local(t.a()), neutral.local(t.b()), neutral.local(t.c()));
        }).toList();
        double radius = 0;
        for (var t : local) radius = Math.max(radius, radius(t));
        hullRadius = radius;
        var pivot = definition.pivot();
        AABB bounds = new AABB(pivot, pivot);
        for (var face : definition.faces()) {
            var triangle = face.neutral();
            bounds = bounds.minmax(new AABB(triangle.a(), triangle.b())).minmax(new AABB(triangle.c(), triangle.c()));
        }
        neutralSurface = new MovingTriangleViews.Surface(identity(0), bounds,
                new TriangleMesh(definition.faces().stream().map(RilgarFloatMedia.Face::neutral).toList()));
        pending = new MovingTriangleViews.Surface(identity(0),
                new AABB(pivot, pivot).inflate(radius + 1e-4), null);
    }

    /**
     * Supply authoritative state 0 or a validated checkpoint for this exact float. Old saves
     * without a row-1041 checkpoint have no implicit phases. A load always checks the new scene.
     */
    public boolean initialize(TriangleMesh baked, RilgarFloatClock.State clock, RilgarFloatClearance.Scene scene) {
        if (retired || accepted != null || baked != definition.baked() || clock == null) return false;
        var first = frame(clock);
        if (!RilgarFloatClearance.clear(this, baked, scene, first, first)) return false;
        accepted = first;
        return true;
    }

    /**
     * Prepare the next interval without publishing. This lets the owner validate all rider
     * carry queues while the exact predecessor is still accepted.
     */
    public Optional<Transition> prepare(TriangleMesh baked, Frame predecessor, RilgarFloatClock.Cadence cadence,
                                        RilgarFloatClearance.Scene scene) {
        if (retired || accepted == null || accepted != predecessor || baked != definition.baked()
                || scene == null || cadence == null || !cadence.follows(predecessor.clock)) {
            return Optional.empty();
        }
        var after = frame(RilgarFloatClock.next(predecessor.clock, cadence));
        if (!RilgarFloatClearance.clear(this, baked, scene, predecessor, after)) return Optional.empty();
        return Optional.of(new Transition(predecessor, after, scene.riders()));
    }

    /**
     * Recheck a fresh loaded scene on the owning thread before publication. For a ridden step
     * the owner must apply the checked rider batch, with ready carry queues, before returning
     * true. A false result must leave the entire batch untouched. The callback must not reenter
     * the float controller. This method neither creates a live owner nor sends an ACK frame.
     */
    public boolean commit(Transition step, RilgarFloatClearance.Scene scene, BooleanSupplier applyRiders) {
        if (retired || committing != null || step == null || accepted != step.before || scene == null
                || !step.riders.equals(scene.riders())
                || !RilgarFloatClearance.clear(this, definition.baked(), scene, step.before, step.after)) {
            return false;
        }
        if (!step.riders.isEmpty()) {
            if (applyRiders == null) return false;
            committing = step;
            try {
                if (!applyRiders.getAsBoolean()) return false;
            } finally {
                committing = null;
            }
        }
        accepted = step.after;
        return true;
    }

    /** Single-operation convenience for an unoccupied hull only. */
    public Optional<Transition> advance(TriangleMesh baked, Frame predecessor, RilgarFloatClock.Cadence cadence,
                                        RilgarFloatClearance.Scene scene) {
        if (scene == null || !scene.riders().isEmpty()) return Optional.empty();
        return prepare(baked, predecessor, cadence, scene).filter(step -> commit(step, scene, null));
    }

    Optional<Frame> accepted() { return Optional.ofNullable(accepted); }
    boolean committing(Transition step) { return step != null && committing == step; }

    public Optional<Frame> accepted(TriangleMesh installedBaked) {
        return installedBaked == definition.baked() ? accepted() : Optional.empty();
    }

    public Pose neutralPose() { return neutral; }

    /** Ready pose and collision share this frame; pending is unavailable, rather than a solid proxy. */
    public List<MovingTriangleViews.Surface> surfaces(TriangleMesh installedBaked) {
        return retired ? List.of() : List.of(accepted(installedBaked).map(Frame::surface).orElse(pending));
    }

    /** Resolve a face only from the accepted mover-local mesh, never from a composed query's indices. */
    public Optional<RilgarFloatMedia.Face> face(Frame frame, int index) {
        if (frame == null || frame != accepted || index < 0 || index >= definition.faces().size()) return Optional.empty();
        return Optional.of(definition.faces().get(index));
    }

    public void retire() {
        retired = true;
        accepted = null;
    }

    private MovingTriangleViews.Identity identity(long revision) {
        return new MovingTriangleViews.Identity(RilgarFloatMedia.CARRIER_ROW, definition.generation(), revision);
    }

    /** Product clearance path between discrete samples; not a claim about retail sub-tick movement. */
    record Arc(double pitch, double roll, double pitchChange, double rollChange) {
        double angularTravel() { return Math.abs(pitchChange) + Math.abs(rollChange); }
    }

    static Arc arc(RilgarFloatClock.State before, RilgarFloatClock.State after) {
        double pitch = before.pitch(), roll = before.roll();
        return new Arc(pitch, roll, after.pitch() - pitch, after.roll() - roll);
    }

    Pose between(Arc arc, double fraction) {
        return pose(arc.pitch + arc.pitchChange * fraction, arc.roll + arc.rollChange * fraction);
    }

    List<Triangle> localFaces() { return local; }

    double hullRadius() { return hullRadius; }

    static double radius(Triangle t) {
        return Math.max(t.a().length(), Math.max(t.b().length(), t.c().length()));
    }

    static Triangle transform(Pose pose, Triangle face) {
        return new Triangle(pose.world(face.a()), pose.world(face.b()), pose.world(face.c()));
    }

    private Frame frame(RilgarFloatClock.State clock) {
        if (clock.updates() == 0) return new Frame(clock, neutral, neutralSurface);
        var pose = pose(clock.pitch(), clock.roll());
        var transformed = new ArrayList<Triangle>(local.size());
        AABB bounds = new AABB(pose.pivot, pose.pivot);
        for (var face : local) {
            var t = transform(pose, face);
            transformed.add(t);
            bounds = bounds.minmax(new AABB(t.a(), t.b())).minmax(new AABB(t.c(), t.c()));
        }
        return new Frame(clock, pose,
                new MovingTriangleViews.Surface(identity(clock.updates()), bounds, new TriangleMesh(transformed)));
    }

    private Pose pose(double pitch, double roll) {
        return new Pose(definition.pivot(), basis(new Vec3(1, 0, 0), pitch, roll),
                basis(new Vec3(0, 1, 0), pitch, roll), basis(new Vec3(0, 0, 1), pitch, roll));
    }

    private Vec3 basis(Vec3 localAxis, double pitch, double roll) {
        double y = localAxis.y * Math.cos(roll) - localAxis.z * Math.sin(roll);
        double z = localAxis.y * Math.sin(roll) + localAxis.z * Math.cos(roll);
        double x = localAxis.x * Math.cos(pitch) + z * Math.sin(pitch);
        z = z * Math.cos(pitch) - localAxis.x * Math.sin(pitch);
        double yaw = definition.sourceYaw();
        return RilgarCourseTransform.sourceToWorldDirection(x * Math.cos(yaw) - y * Math.sin(yaw),
                x * Math.sin(yaw) + y * Math.cos(yaw), z);
    }
}
