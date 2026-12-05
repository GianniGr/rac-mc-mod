package com.github.giannigr.racmc.levels.rac1.rilgar.floatdeck;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.games.rac1.asset.level.RilgarFloatMedia;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Scope;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformMovement;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class RilgarFloatMotionTest {
    private static final RilgarFloatClock.State ZERO_PHASES = new RilgarFloatClock.State(0, 0, 0);
    // Synthetic stand-in for an independently observed NTSC update. No live authority is inferred.
    private static final RilgarFloatClock.Cadence FIRST_UPDATE =
            RilgarFloatClock.verifiedNtscUpdate(1, 1f / 60f).orElseThrow();

    @Test
    void continuousSceneRefusesObstacleBetweenClearEndpointsAndHoldsOnMissingCoverage() {
        var face = new Triangle(new Vec3(3, 1, 0), new Vec3(3.0002, 1, 0), new Vec3(3, 1, .0002));
        var definition = fixture(face);
        var motion = new RilgarFloatMotion(definition);
        var region = new AABB(-4, 0, -4, 4, 4, 4);
        var baked = definition.baked();
        assertFalse(motion.initialize(baked, ZERO_PHASES, new RilgarFloatClearance.Scene(baked, null,
                new AABB(-2, 0, -2, 2, 4, 2), List.of(), List.of(), List.of())));
        assertTrue(motion.initialize(baked, ZERO_PHASES, new RilgarFloatClearance.Scene(baked, null,
                region, List.of(), List.of(), List.of())));
        var first = motion.accepted(baked).orElseThrow();
        var arc = RilgarFloatMotion.arc(ZERO_PHASES, RilgarFloatClock.next(ZERO_PHASES, FIRST_UPDATE));
        var middle = motion.between(arc, .5).fromNeutral(motion.neutralPose(),
                face.a().add(.00005, 0, .00005));
        var obstacle = new AABB(middle, middle).inflate(.00002);
        assertFalse(first.surface().mesh().overlaps(obstacle));
        assertTrue(motion.advance(baked, first, FIRST_UPDATE, new RilgarFloatClearance.Scene(baked, null,
                region, List.of(), List.of(), List.of())).isEmpty());
        assertTrue(motion.advance(baked, first, FIRST_UPDATE, new RilgarFloatClearance.Scene(baked, first,
                region, List.of(), List.of(obstacle), List.of())).isEmpty());
        assertSame(first, motion.accepted(baked).orElseThrow());
        var next = motion.advance(baked, first, FIRST_UPDATE, new RilgarFloatClearance.Scene(baked, first,
                region, List.of(), List.of(), List.of())).orElseThrow().after();
        assertFalse(next.surface().mesh().overlaps(obstacle));
        assertEquals(1, next.clock().updates());
    }

    @Test
    void clearanceChecksWholeUprightRiderAndMatchingPresentationFrame() {
        var definition = carryFixture();
        var motion = new RilgarFloatMotion(definition);
        var baked = definition.baked();
        var region = new AABB(-1, 0, -1, 1, 4, 1);
        var rider = rider();
        var feet = rider.feet();
        var ceiling = new AABB(.019, 2.7, -.001, .021, 2.9, .001);
        assertTrue(motion.initialize(baked, ZERO_PHASES, new RilgarFloatClearance.Scene(baked, null,
                region, List.of(), List.of(), List.of(rider))));
        var first = motion.accepted(baked).orElseThrow();
        assertTrue(motion.prepare(baked, first, FIRST_UPDATE, new RilgarFloatClearance.Scene(baked, first,
                region, List.of(), List.of(ceiling), List.of(rider))).isEmpty());
        var clear = new RilgarFloatClearance.Scene(baked, first, region, List.of(), List.of(), List.of(rider));
        var next = motion.prepare(baked, first, FIRST_UPDATE, clear).orElseThrow();
        assertTrue(motion.commit(next, clear, () -> true)); // No entity is moved in this geometry fixture.
        assertSame(next.after().surface(), motion.surfaces(baked).getFirst());
        assertTrue(motion.accepted(new TriangleMesh(List.of())).isEmpty());
        var point = next.after().pose().fromNeutral(motion.neutralPose(), new Vec3(.02, 1, 0));
        var hit = next.after().surface().mesh().clip(point.add(0, .01, 0), point.add(0, -.01, 0)).orElseThrow();
        close(point, hit.point());
        assertTrue(next.carriedFeet(feet).distanceToSqr(feet) > 0);
    }

    @Test
    void preparedRiddenPoseDoesNotPublishThroughALateObstructionOrUnreadyCarry() {
        var definition = carryFixture();
        var motion = active(definition);
        var baked = definition.baked();
        var before = motion.accepted(baked).orElseThrow();
        var connection = new Connection();
        var watcher = new RilgarFloatCarry(motion, before, connection, 7);
        var rider = rider();
        var region = new AABB(-1, 0, -1, 1, 4, 1);
        var clear = new RilgarFloatClearance.Scene(baked, before, region, List.of(), List.of(), List.of(rider));
        var obstructed = new RilgarFloatClearance.Scene(baked, before, region, List.of(),
                List.of(new AABB(.019, 2.7, -.001, .021, 2.9, .001)), List.of(rider));
        var step = motion.prepare(baked, before, FIRST_UPDATE, clear).orElseThrow();
        assertSame(before.surface(), motion.surfaces(baked).getFirst());
        assertTrue(motion.advance(baked, before, FIRST_UPDATE, clear).isEmpty());
        assertFalse(motion.commit(step, clear, null));
        assertFalse(motion.commit(step, obstructed, () -> {
            throw new AssertionError("Commit must not apply riders after the scene became obstructed");
        }));
        connection.ready = false;
        assertFalse(motion.commit(step, clear, () -> watcher.canCarry(step, rider)));
        assertSame(before.surface(), motion.surfaces(baked).getFirst());
        assertEquals(Vec3.ZERO, connection.frames.offset());
        assertTrue(watcher.recordChecked(step, rider, step.carriedFeet(rider.feet())).isEmpty());

        connection.ready = true;
        assertFalse(watcher.canCarry(step, rider())); // Only the exact checked rider may carry.
        var issued = new ArrayList<RilgarFloatCarry.Receipt>();
        assertTrue(motion.commit(step, clear, () -> {
            assertSame(before, motion.accepted().orElseThrow());
            return issued.add(watcher.recordChecked(step, rider, step.carriedFeet(rider.feet())).orElseThrow());
        }));
        assertFalse(motion.commit(step, clear, () -> true)); // Predecessor has since advanced.
        assertTrue(watcher.acknowledge(issued.getFirst()));
    }

    @Test
    void acceptedClockHoldsAndPublishesOnePoseWithStableFaces() {
        var definition = fixture();
        var motion = new RilgarFloatMotion(definition);
        var seeded = new RilgarFloatClock.State(0, -.3f, -1.1f);
        var pending = motion.surfaces(definition.baked()).getFirst();
        var region = new AABB(-4, 0, -4, 4, 4, 4);
        var scene = new RilgarFloatClearance.Scene(definition.baked(), null, region, List.of(), List.of(), List.of());
        assertTrue(pending.mesh() == null);
        assertFalse(motion.initialize(new TriangleMesh(List.of()), seeded, scene));
        assertFalse(motion.initialize(definition.baked(), seeded, null));
        assertFalse(motion.initialize(definition.baked(), null, scene));
        assertSame(pending, motion.surfaces(definition.baked()).getFirst());
        assertTrue(motion.initialize(definition.baked(), seeded, scene));
        var initial = motion.accepted().orElseThrow();
        assertEquals(seeded, initial.clock());
        assertEquals(motion.neutralPose(), initial.pose());
        assertEquals(1041, initial.surface().identity().placement());
        assertEquals(42, initial.surface().identity().generation());
        assertEquals(140, initial.surface().mesh().size());

        assertTrue(motion.advance(definition.baked(), initial, FIRST_UPDATE, null).isEmpty());
        assertSame(initial.surface(), motion.surfaces(definition.baked()).getFirst());
        var stepScene = new RilgarFloatClearance.Scene(definition.baked(), initial, region, List.of(), List.of(), List.of());
        assertTrue(motion.advance(definition.baked(), initial, null, stepScene).isEmpty());
        var first = motion.advance(definition.baked(), initial, FIRST_UPDATE, stepScene).orElseThrow();
        assertEquals(1, first.after().clock().updates());
        assertEquals(1, first.after().surface().identity().revision());
        assertSame(first.after().surface(), motion.surfaces(definition.baked()).getFirst());
        assertSame(pending, motion.surfaces(new TriangleMesh(List.of())).getFirst());
        assertEquals(1065, motion.face(first.after(), 126).orElseThrow().placement());
        assertEquals(6, motion.face(first.after(), 126).orElseThrow().sourceFace());
        assertTrue(motion.face(initial, 126).isEmpty());
        assertTrue(motion.advance(definition.baked(), initial, FIRST_UPDATE, stepScene).isEmpty());

        // Independent source-basis check at the first observed update, yaw zero in this control.
        float rad = .017453292f;
        double pitch = rad * (float) Math.sin(-.3f + (47.2f * rad) * (1f / 60f));
        double roll = 2 * rad * (float) Math.sin(-1.1f + (63.7f * rad) * (1f / 60f));
        var pose = first.after().pose();
        close(new Vec3(Math.cos(pitch), -Math.sin(pitch), 0), pose.axisX());
        close(new Vec3(Math.sin(roll) * Math.sin(pitch), Math.sin(roll) * Math.cos(pitch), -Math.cos(roll)), pose.axisY());
        var local = new Vec3(.25, .75, .5);
        close(pose.world(local), first.carriedFeet(first.before().pose().world(local)));
        var source = definition.faces().getFirst().neutral();
        var neutralBasis = new RilgarFloatMotion.Pose(definition.pivot(),
                new Vec3(1, 0, 0), new Vec3(0, 0, -1), new Vec3(0, 1, 0));
        var movingVertex = pose.world(neutralBasis.local(source.a()));
        assertTrue(pose.axisX().lengthSqr() > .99999 && first.after().surface().bounds().inflate(1e-8).contains(movingVertex));
        var hit = first.after().surface().mesh().clip(movingVertex.add(.15, .2, .15), movingVertex.add(.15, -.2, .15));
        assertTrue(hit.isPresent());
        motion.retire();
        assertTrue(motion.surfaces(definition.baked()).isEmpty());
        assertTrue(motion.advance(definition.baked(), first.after(), FIRST_UPDATE, stepScene).isEmpty());
    }

    @Test
    void doesNotInventPhases() {
        assertThrows(IllegalArgumentException.class, () -> new RilgarFloatClock.State(0, Float.NaN, 0));
        assertThrows(IllegalArgumentException.class, () -> new RilgarFloatClock.State(0, 0, (float) Math.PI));
        assertThrows(IllegalArgumentException.class, () -> new RilgarFloatClock.State(-1, 0, 0));
        assertTrue(RilgarFloatClock.verifiedNtscUpdate(1, .05f).isEmpty());
        assertTrue(RilgarFloatClock.verifiedNtscUpdate(1, 1f / 50f).isEmpty());
        assertTrue(RilgarFloatClock.verifiedNtscUpdate(0, 1f / 60f).isEmpty());
    }

    @Test
    void restoredCheckpointKeepsThePoseAndRequiresTheNextObservedUpdate() {
        var definition = fixture();
        var baked = definition.baked();
        var region = new AABB(-4, 0, -4, 4, 4, 4);
        var scene = new RilgarFloatClearance.Scene(baked, null, region, List.of(), List.of(), List.of());
        float pi = (float) Math.PI;
        var seeded = new RilgarFloatClock.State(0, Math.nextDown(pi), -pi);
        var motion = new RilgarFloatMotion(definition);
        assertTrue(motion.initialize(baked, seeded, scene));
        var first = motion.accepted(baked).orElseThrow();
        var next = motion.advance(baked, first, FIRST_UPDATE,
                new RilgarFloatClearance.Scene(baked, first, region, List.of(), List.of(), List.of()))
                .orElseThrow().after();
        assertTrue(next.clock().pitchPhase() < 0);
        assertTrue(next.clock().rollPhase() > -pi && next.clock().rollPhase() < 0);

        var restored = new RilgarFloatMotion(definition);
        assertTrue(restored.initialize(baked, next.clock(), scene));
        var baseline = restored.accepted(baked).orElseThrow();
        assertEquals(next.pose(), baseline.pose());
        assertEquals(next.surface().identity(), baseline.surface().identity());
        var current = new RilgarFloatClearance.Scene(baked, baseline, region, List.of(), List.of(), List.of());
        assertTrue(restored.advance(baked, baseline, FIRST_UPDATE, current).isEmpty());
        var skipped = RilgarFloatClock.verifiedNtscUpdate(3, 1f / 60f).orElseThrow();
        assertTrue(restored.advance(baked, baseline, skipped, current).isEmpty());
        var second = RilgarFloatClock.verifiedNtscUpdate(2, 1f / 60f).orElseThrow();
        assertEquals(2, restored.advance(baked, baseline, second, current).orElseThrow().after().clock().updates());
    }

    @Test
    void carryAckUsesExactWatcherAndOldestNativeQueueStepThenDrainsOnDeparture() {
        var definition = carryFixture();
        var motion = active(definition);
        var old = motion.accepted().orElseThrow();
        var connection = new Connection();
        long earlier = connection.recordPlatformStep(new Vec3(0, .1, 0));
        var carry = new RilgarFloatCarry(motion, old, connection, 7);
        assertTrue(carry.canCarry(old));
        var rider = rider();
        var committed = carryStep(motion, definition, rider, carry);
        var step = committed.step();
        var feet = rider.feet();
        var receipt = committed.receipt();
        assertEquals(0, receipt.predecessor());
        assertEquals(1, receipt.revision());
        close(new Vec3(0, .1, 0).add(step.carriedFeet(feet).subtract(feet)), connection.frames.offset());
        close(step.carriedFeet(feet).subtract(feet), connection.frames.offset(false,
                scope -> scope.level().equals(RilgarRaceCourse.LEVEL)));
        close(new Vec3(0, .1, 0), connection.frames.offset(true, scope -> false));
        assertEquals(Vec3.ZERO, connection.frames.offset(false, scope -> false));
        assertFalse(carry.canCarry(step.after()));
        var wrong = new RilgarFloatCarry.Receipt(8, receipt.generation(), receipt.predecessor(),
                receipt.revision(), receipt.sequence(), receipt.teleport());
        assertFalse(carry.acknowledge(wrong));
        assertFalse(carry.acknowledge(receipt)); // Must not skip the prior platform step.
        connection.acknowledgePlatformStep(earlier);
        carry.retire();
        assertFalse(carry.retired());
        assertTrue(carry.acknowledge(receipt));
        assertEquals(Vec3.ZERO, connection.frames.offset());
        assertEquals(Vec3.ZERO, connection.frames.offset(false, scope -> true));
        assertTrue(carry.retired());
        assertFalse(carry.acknowledge(receipt));
    }

    @Test
    void rejectedCarryNeedsAcknowledgedVanillaRebaseAndFreshBaseline() {
        var definition = carryFixture();
        var motion = active(definition);
        var first = motion.accepted().orElseThrow();
        var connection = new Connection();
        var carry = new RilgarFloatCarry(motion, first, connection, 7);
        var rider = rider();
        var committed = carryStep(motion, definition, rider, carry);
        var step = committed.step();
        var receipt = committed.receipt();
        assertTrue(carry.reject(receipt));
        assertFalse(carry.canCarry(step.after()));
        assertFalse(carry.acknowledge(receipt));
        assertFalse(carry.retireAfterRebase());
        connection.ready = true;
        assertTrue(carry.retireAfterRebase());
        assertTrue(carry.retired());
        assertThrows(IllegalArgumentException.class, () -> new RilgarFloatCarry(motion, first, connection, 8));
        var next = new RilgarFloatCarry(motion, step.after(), connection, 8);
        assertTrue(next.canCarry(step.after()));
        assertFalse(next.acknowledge(receipt));
    }

    private static RilgarFloatMotion active(RilgarFloatMedia.Definition definition) {
        var motion = new RilgarFloatMotion(definition);
        assertTrue(motion.initialize(definition.baked(), ZERO_PHASES, new RilgarFloatClearance.Scene(definition.baked(), null,
                new AABB(-1, 0, -1, 1, 4, 1), List.of(), List.of(), List.of())));
        return motion;
    }

    private record Committed(RilgarFloatMotion.Transition step, RilgarFloatCarry.Receipt receipt) {}

    private static Committed carryStep(RilgarFloatMotion motion, RilgarFloatMedia.Definition definition,
                                       RilgarFloatClearance.Rider rider, RilgarFloatCarry watcher) {
        var first = motion.accepted().orElseThrow();
        var scene = new RilgarFloatClearance.Scene(definition.baked(), first,
                new AABB(-1, 0, -1, 1, 4, 1), List.of(), List.of(), List.of(rider));
        var step = motion.prepare(definition.baked(), first, FIRST_UPDATE, scene).orElseThrow();
        var receipts = new ArrayList<RilgarFloatCarry.Receipt>();
        assertTrue(motion.commit(step, scene, () -> {
            var feet = rider.feet();
            assertTrue(watcher.recordChecked(step, rider, feet.add(0, 1, 0)).isEmpty());
            assertTrue(watcher.recordChecked(step, rider(), step.carriedFeet(feet)).isEmpty());
            return receipts.add(watcher.recordChecked(step, rider, step.carriedFeet(feet)).orElseThrow());
        }));
        return new Committed(step, receipts.getFirst());
    }

    private static RilgarFloatClearance.Rider rider() {
        var feet = new Vec3(.02, 1.00005, 0);
        return new RilgarFloatClearance.Rider(feet, new AABB(.019, feet.y, -.001, .021, feet.y + 1.8, .001));
    }

    private static RilgarFloatMedia.Definition carryFixture() {
        return fixture(new Triangle(new Vec3(.01, 1, -.004), new Vec3(.03, 1, -.004), new Vec3(.02, 1, .004)));
    }

    private static RilgarFloatMedia.Definition fixture() {
        return fixture(null);
    }

    private static RilgarFloatMedia.Definition fixture(Triangle commonFace) {
        var faces = new ArrayList<RilgarFloatMedia.Face>();
        for (int i = 0; i < 140; i++) {
            int row = i < 70 ? 1041 : 1060 + (i - 70) / 10;
            int index = i < 70 ? i : (i - 70) % 10;
            double y = 2 - i * .001;
            var face = commonFace != null ? commonFace
                    : new Triangle(new Vec3(0, y, 0), new Vec3(1, y, 0), new Vec3(0, y, 1));
            faces.add(new RilgarFloatMedia.Face(row, index, face));
        }
        return new RilgarFloatMedia.Definition(new TriangleMesh(List.of()), 42, new Vec3(0, 1, 0), 0, faces);
    }

    private static void close(Vec3 expected, Vec3 actual) {
        assertTrue(expected.distanceToSqr(actual) < 1e-20, () -> expected + " != " + actual);
    }

    private static final class Connection implements PlatformMovement {
        final PlatformCarryFrames frames = new PlatformCarryFrames();
        int teleport;
        boolean ready = true;

        @Override public boolean canCarryOnPlatform() { return ready && frames.hasCapacity(); }
        @Override public long recordPlatformStep(Vec3 displacement) { return frames.add(displacement); }
        @Override public boolean canCarryOnPlatform(Scope scope) { return canCarryOnPlatform(); }
        @Override public long recordPlatformStep(Scope scope, Vec3 displacement) {
            return frames.add(scope, displacement);
        }
        @Override public boolean acknowledgePlatformStep(Scope scope, long sequence) {
            return frames.acknowledge(scope, sequence);
        }
        @Override public boolean hasPlatformStep(Scope scope, long sequence) {
            return frames.contains(scope, sequence);
        }
        @Override public boolean correctPlatformStep(Scope scope, long sequence) {
            if (!frames.canCorrect(scope, sequence)) return false;
            frames.clear();
            teleport++;
            ready = false;
            return true;
        }
        @Override public void acknowledgePlatformStep(long sequence) { frames.acknowledge(sequence); }
        @Override public boolean hasPlatformStep(long sequence) { return frames.contains(sequence); }
        @Override public int platformTeleportId() { return teleport; }
    }
}
