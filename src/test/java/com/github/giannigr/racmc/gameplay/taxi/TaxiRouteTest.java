package com.github.giannigr.racmc.gameplay.taxi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Motion;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Pose;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Rail;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Segment;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Stop;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class TaxiRouteTest {
    @Test
    void halfTurnKeepsSignedMotionAndBoundsTheIntermediateRiderArc() {
        var source = new Pose(new Vec3(3, 5, 6), 0);
        var destination = new Pose(new Vec3(5, 6, 6), 180);
        var clockwise = new Segment(source, destination, 180);
        var counterclockwise = new Segment(source, destination, -180);
        Vec3 offset = new Vec3(1, .2, 0);
        Vec3 feet = source.pivot().add(offset);
        assertTrue(source.carryTo(destination, feet)
                .distanceToSqr(destination.pivot().add(-1, .2, 0)) < 1E-12);
        assertEquals(1, clockwise.arcMargin(offset), 1E-12);
        assertEquals(1, counterclockwise.arcMargin(offset), 1E-12);
        assertEquals(180, clockwise.signedTurn());
        assertEquals(-180, counterclockwise.signedTurn());
        assertThrows(IllegalArgumentException.class, () -> new Segment(source, destination, 90));
    }

    @Test
    void railMustStartAndFinishAtItsOwnDockAndConnectEveryInterval() {
        var source = new Pose(new Vec3(3, 5, 6), 0);
        var middle = new Pose(new Vec3(5, 5, 6), 0);
        var destination = new Pose(new Vec3(9, 6, 6), 0);
        var first = new Segment(source, middle, 0);
        var second = new Segment(middle, destination, 0);
        var from = new Stop(2, source);
        var to = new Stop(4, destination);
        assertEquals(destination, new Rail(from, to, List.of(new Motion(List.of(first, second))))
                .ticks().getFirst().to());
        assertThrows(IllegalArgumentException.class, () -> new Motion(List.of(first, first)));
        assertThrows(IllegalArgumentException.class, () -> new Rail(from, to, List.of(new Motion(List.of(second)))));
        assertThrows(IllegalArgumentException.class, () -> new Rail(from, to, List.of(new Motion(List.of(first)))));
    }

    @Test
    void splitsUnsafeMultiRiderTurnWithoutChangingSafeCadenceOrExactDock() {
        var source = new Pose(new Vec3(48, 82.7, 65), 0);
        var firstFeet = source.pivot().add(-.4, .3, 0);
        var edgeFeet = source.pivot().add(1.25, .3, 0);
        var turning = new Pose(source.pivot(), 25);
        var chord = source.carryTo(turning, edgeFeet).subtract(edgeFeet);
        var dock = new Pose(source.pivot().add(chord.normalize().scale(.58)), 25);
        var middle = new Pose(source.pivot().lerp(dock.pivot(), .5), 12.5F);
        var first = new Segment(source, middle, 12.5F);
        var last = new Segment(middle, dock, 12.5F);
        var planned = new Motion(List.of(first, last));
        assertTrue(TaxiRoute.withinCarryReach(planned.from().carryTo(planned.to(), firstFeet).subtract(firstFeet)));
        assertTrue(planned.from().carryTo(planned.to(), edgeFeet).distanceTo(edgeFeet) > 1);

        var split = planned.carryStep(1.5);
        assertNotNull(split);
        assertEquals(List.of(first), split.head().segments());
        var tail = split.tail();
        assertNotNull(tail);
        var finish = tail.carryStep(1.5);
        assertNotNull(finish);
        assertSame(tail, finish.head());
        assertNull(finish.tail());
        assertEquals(List.of(last), finish.head().segments());
        assertSame(dock, finish.head().to());
        for (var feet : List.of(firstFeet, edgeFeet)) {
            var halfway = source.carryTo(split.head().to(), feet);
            var arrived = middle.carryTo(finish.head().to(), halfway);
            assertTrue(TaxiRoute.withinCarryReach(halfway.subtract(feet)));
            assertTrue(TaxiRoute.withinCarryReach(arrived.subtract(halfway)));
            assertTrue(arrived.distanceTo(source.carryTo(dock, feet)) < 1E-12);
        }
    }

    @Test
    void subdividingSignedHalfTurnsPreservesTheirDirectionAndEndsAtTheSamePose() {
        var start = new Pose(new Vec3(5, 6, 8), 170);
        var dock = new Pose(start.pivot(), -10);
        for (float turn : new float[]{180, -180}) {
            var motion = new Motion(List.of(new Segment(start, dock, turn)));
            int steps = 0;
            while (motion != null && steps++ < 10) {
                var step = motion.carryStep(1.25);
                assertNotNull(step);
                for (var segment : step.head().segments()) {
                    assertEquals(Math.signum(turn), Math.signum(segment.signedTurn()));
                }
                if (step.tail() == null) assertSame(dock, step.head().to());
                motion = step.tail();
            }
            assertNull(motion);
            assertTrue(steps > 1);
        }
    }

    @Test
    void rejectedSecondCarryDoesNotRunAnyAcceptanceEffectsAndCanRetry() {
        var proposed = List.of(new Vec3(.4, 0, 0), new Vec3(1.01, 0, 0));
        var accepted = new ArrayList<Vec3>();
        assertEquals(StandingTaxi.Status.UNAVAILABLE, StandingTaxi.acceptBatch(proposed,
                carry -> TaxiRoute.withinCarryReach(carry) ? carry : null, accepted::addAll));
        assertTrue(accepted.isEmpty());

        var retried = proposed.stream().map(carry -> carry.scale(.5)).toList();
        assertEquals(StandingTaxi.Status.READY, StandingTaxi.acceptBatch(retried,
                carry -> TaxiRoute.withinCarryReach(carry) ? carry : null, accepted::addAll));
        assertEquals(retried, accepted);
    }
}
