package com.github.giannigr.racmc.rilgar.taxi;

import com.github.giannigr.racmc.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.collision.MovingTriangleViews;
import com.github.giannigr.racmc.collision.MovingTriangleViews.Identity;
import com.github.giannigr.racmc.collision.MovingTriangleViews.Surface;
import com.github.giannigr.racmc.collision.TriangleMovement;
import com.github.giannigr.racmc.collision.TriangleSweep;
import com.github.giannigr.racmc.rilgar.RilgarRaceCourse;
import com.github.giannigr.racmc.taxi.StandingTaxi.Accepted;
import com.github.giannigr.racmc.taxi.StandingTaxi.Phase;
import com.github.giannigr.racmc.taxi.StandingTaxi.Status;
import com.github.giannigr.racmc.taxi.TaxiRiders;
import com.github.giannigr.racmc.taxi.TaxiRoute.Deck;
import com.github.giannigr.racmc.taxi.TaxiRoute.Motion;
import com.github.giannigr.racmc.taxi.TaxiRoute.Pose;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/** Opt-in binding of the exact parked/accepted cab solids to the shared movement and ray readers. */
final class RilgarTaxiCollision implements Deck, AutoCloseable {
    static final int WATERFRONT_CAB = 1345;
    static final int PLAZA_CAB = 1346;
    private static final String NTSC_BAKED = "a0226a173625fe984499a950411b09a7680ad9985c8d01e0d82049ef3ca2aca9";
    private static final String PAL_BAKED = "10576504f52732850b2ec61444078262263a07b6cc2902ad4505f475c303ecc1";

    private record Frame(Entity cab, Pose pose, long revision, RilgarTaxiHull.Posed geometry) {}

    private final Level level;
    private final RilgarTaxiHull hull;
    private final Rac1StaticCollision.Result baked;
    private final long generation;
    // Keep retired placement identities until the generation ends so revision zero cannot be reused.
    private final Map<Integer, Frame> frames = new LinkedHashMap<>();
    private final Supplier<List<Surface>> provider = this::surfaces;
    private boolean closed;

    /** The caller owns registration on the level thread, and closes on media/admission withdrawal. */
    RilgarTaxiCollision(Level level, RilgarTaxiHull hull, Rac1StaticCollision.Result baked, long generation) {
        if (!RilgarRaceCourse.LEVEL.equals(level.dimension()) || generation < 0
                || !NTSC_BAKED.equals(baked.geometrySha256()) && !PAL_BAKED.equals(baked.geometrySha256())
                || LevelTriangleMeshes.get(level).orElse(null) != baked.mesh()) {
            throw new IllegalArgumentException("Standing taxi requires the admitted L05 baked geometry");
        }
        this.level = level;
        this.hull = Objects.requireNonNull(hull);
        this.baked = baked;
        this.generation = generation;
        MovingTriangleViews.attach(level, provider);
    }

    boolean belongsTo(Level world) { return !closed && level == world; }
    long generation() { return generation; }

    /** Accept only an aligned, tracked view. The authored placement stays with the cab, not the stop. */
    boolean publish(int placement, Entity cab, Accepted accepted) {
        if (closed || !tracked(cab) || !aligned(cab, accepted.pose()) || accepted.revision() < 0
                || accepted.phase() == Phase.RETIRED || placement != WATERFRONT_CAB && placement != PLAZA_CAB) return false;
        var old = frames.get(placement);
        if (frames.containsKey(placement)) {
            if (old == null || old.cab() != cab || accepted.revision() < old.revision()) return false;
            if (accepted.revision() == old.revision()) return old.pose().equals(accepted.pose());
        } else if (frames.values().stream().anyMatch(frame -> frame != null && frame.cab() == cab)) {
            return false;
        }
        frames.put(placement, new Frame(cab, accepted.pose(), accepted.revision(), hull.pose(accepted.pose())));
        return true;
    }

    void withdraw(int placement, Entity cab) {
        var frame = frames.get(placement);
        if (frame != null && frame.cab() == cab) frames.put(placement, null);
    }

    boolean published(int placement, Entity cab, Accepted accepted) {
        var frame = frames.get(placement);
        return !closed && frame != null && frame.cab() == cab && frame.revision() == accepted.revision()
                && frame.pose().equals(accepted.pose()) && tracked(cab) && aligned(cab, frame.pose())
                && LevelTriangleMeshes.get(level).orElse(null) == baked.mesh();
    }

    @Override public AABB bounds(Pose pose) { return geometry(pose).bounds(); }

    @Override public boolean supports(Pose pose, AABB body) {
        return !closed && LevelTriangleMeshes.get(level).orElse(null) == baked.mesh()
                && geometry(pose).supports(body) && !baked.mesh().overlaps(body)
                && !TriangleMovement.supported(baked.mesh(), body, RilgarTaxiHull.CONTACT_DEPTH);
    }

    /** Surface proof only; the link still needs its separate loaded native, containment and rider checks. */
    Status bakedClearance(Motion motion) {
        if (closed || !(level instanceof ServerLevel server)
                || LevelTriangleMeshes.get(level).orElse(null) != baked.mesh()) return Status.UNAVAILABLE;
        var sweep = new TriangleSweep(baked.mesh());
        for (var segment : motion.segments()) {
            var readiness = TaxiRiders.readiness(server, hull.sweepBounds(segment));
            if (readiness != Status.READY) return readiness;
            var hit = hull.sweep(sweep, segment);
            if (hit != null) {
                return hit.baked().status() == TriangleSweep.Status.CONTACT ? Status.BLOCKED : Status.UNAVAILABLE;
            }
        }
        return Status.READY;
    }

    private RilgarTaxiHull.Posed geometry(Pose pose) {
        for (var frame : frames.values()) {
            if (frame != null && frame.pose().equals(pose)) return frame.geometry();
        }
        // P177 also asks about proposed end poses. A support query never publishes one.
        return hull.pose(pose);
    }

    private List<Surface> surfaces() {
        var result = new ArrayList<Surface>(frames.size());
        boolean bakedReady = LevelTriangleMeshes.get(level).orElse(null) == baked.mesh();
        frames.forEach((placement, frame) -> {
            if (frame == null || !tracked(frame.cab())) return;
            var geometry = frame.geometry();
            var identity = new Identity(placement, generation, frame.revision());
            result.add(new Surface(identity, geometry.bounds(),
                    bakedReady && aligned(frame.cab(), frame.pose()) ? geometry.solid() : null));
        });
        return List.copyOf(result);
    }

    private boolean tracked(Entity cab) {
        return !cab.isRemoved() && cab.level() == level && level.getEntity(cab.getId()) == cab;
    }

    private static boolean aligned(Entity cab, Pose pose) {
        return pose.pivot().equals(cab.position()) && pose.yaw() == Mth.wrapDegrees(cab.getYRot());
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        MovingTriangleViews.detach(level, provider);
        frames.clear();
    }
}
