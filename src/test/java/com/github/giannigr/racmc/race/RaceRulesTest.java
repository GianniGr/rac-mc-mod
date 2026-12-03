package com.github.giannigr.racmc.race;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.rilgar.RilgarRaceCourse;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class RaceRulesTest {
    private static final List<Vec3> CIRCUIT = List.of(
            v(2, 3), v(2, 7), v(2, 8), v(7, 8), v(8, 8), v(8, 4), v(8, 1),
            v(4, 1), v(2, 1), v(2, 3), v(2, 4));

    @Test
    void acceptsExactlyThreeCompleteLapsAndOrdersFractionalFinishes() {
        var route = route();
        var rider = new RaceProgress(route);
        var rival = new RaceProgress(route);
        rider.sweep(v(2, 2), v(2, 4), 0, 1);
        rival.sweep(v(2, 2), v(2, 4), 0, 1);
        assertEquals(0, rider.completedLaps(), "initial line is an arm, not a lap");
        assertEquals(0, RaceProgress.compare(rider, rival));
        long tick = 1;
        for (int lap = 1; lap <= 3; lap++) {
            for (int i = 1; i < CIRCUIT.size(); i++) {
                var from = CIRCUIT.get(i - 1);
                var to = CIRCUIT.get(i);
                rider.sweep(from, to, tick, tick + 1);
                rival.sweep(from, to, tick + 0.125, tick + 1.125);
                tick++;
            }
            assertEquals(lap, rider.completedLaps());
            assertEquals(lap == 3, rider.finished());
        }
        assertTrue(RaceProgress.compare(rider, rival) < 0);
        assertEquals(0.125, rival.finishTick() - rider.finishTick(), 1e-8);
        double finish = rider.finishTick();
        rider.sweep(v(2, 2), v(2, 4), 100, 101);
        assertEquals(finish, rider.finishTick());
    }

    @Test
    void missesOutsideWidthOrHeightAndDoesNotAdvanceOnShortcutOrReverse() {
        var rider = new RaceProgress(route());
        rider.sweep(v(2, 2), v(2, 4), 0, 1);
        rider.sweep(v(4.5, 6), v(4.5, 8), 1, 2);
        rider.sweep(new Vec3(2, 8, 6), new Vec3(2, 8, 8), 2, 3);
        assertEquals(0, rider.nextGate());
        rider.sweep(v(6, 8), v(8, 8), 3, 4);
        assertEquals(RaceProgress.Notice.MISSED_GATE, rider.notice());
        assertEquals(0, rider.nextGate());
        rider.sweep(v(2, 8), v(2, 6), 4, 5);
        assertEquals(RaceProgress.Notice.WRONG_WAY, rider.notice());
        assertEquals(0, rider.nextGate());
        rider.recovered(v(2, 6));
        assertEquals(RaceProgress.Notice.NONE, rider.notice());
        rider.sweep(v(2, 6), v(2, 7), 5, 6);
        assertEquals(0, rider.nextGate());
        rider.sweep(v(2, 7), v(2, 8), 6, 7);
        assertEquals(1, rider.nextGate());
        rider.sweep(v(2, 2), v(2, 4), 7, 8);
        assertEquals(0, rider.completedLaps());
        assertEquals(RaceProgress.Notice.MISSED_GATE, rider.notice());
    }

    @Test
    void interiorRampOpeningCreditsOnlyAnOrderedForwardCrossingInsideItsBounds() {
        var route = new RilgarRaceInstallation().route();
        var gate = route.gates().get(5);
        var rider = new RaceProgress(route);
        reachInteriorGate(route, rider);

        var lateral = new Vec3(-gate.forward().z, 0, gate.forward().x);
        sweepGate(rider, gate, gate.center().add(0, 12, 0), 6);
        sweepGate(rider, gate, gate.center().add(lateral.scale(4)).add(0, 7, 0), 7);
        assertEquals(5, rider.nextGate(), "excess height or a pass outside the ramp must still miss");

        var from = new Vec3(-14.256444266371966, 65.38125, -107.8163102524861);
        var to = new Vec3(-13.93194314085746, 65.38125, -107.8163102524861);
        rider.sweep(to, from, 8, 9);
        assertEquals(RaceProgress.Notice.WRONG_WAY, rider.notice());
        assertEquals(5, rider.nextGate(), "reverse airborne crossing must still miss");
        rider.sweep(from, to, 9, 10);
        assertEquals(6, rider.nextGate(), "the native boosted ramp jump must count");
        assertEquals(RaceProgress.Notice.NONE, rider.notice());
    }

    @Test
    void aRealMissKeepsGateOrderButUsesLocalDirectionForWarningAndRecovery() {
        var course = new RilgarRaceInstallation();
        var route = course.route();
        var attempt = new RaceAttempt(course, List.of());
        var rider = new RaceAttempt.Rider(route);
        reachInteriorGate(route, rider.progress());
        var east = route.gates().get(6);
        sweepGate(rider.progress(), east, east.center(), 6);
        assertEquals(RaceProgress.Notice.MISSED_GATE, rider.notice());

        var eastReturn = RilgarRaceCourse.rankLegs().get(7);
        var from = eastReturn.get(1);
        var to = eastReturn.get(2);
        for (int tick = 0; tick < 61; tick++) {
            assertFalse(ride(attempt, rider, from.lerp(to, tick / 61.0), from.lerp(to, (tick + 1) / 61.0)).recover());
            assertEquals(RaceProgress.Notice.MISSED_GATE, rider.notice());
            assertEquals(5, rider.progress().nextGate(), "heading detection must not supply gate credit");
        }
        for (int tick = 0; tick < 61; tick++) {
            var effect = ride(attempt, rider, to.lerp(from, tick / 61.0), to.lerp(from, (tick + 1) / 61.0));
            assertEquals(tick >= 40 ? RaceProgress.Notice.WRONG_WAY : RaceProgress.Notice.MISSED_GATE, rider.notice());
            assertEquals(tick == 60, effect.recover(), "actual reverse heading still recovers after 61 ticks");
        }
        rider.recovered(from);
        assertEquals(RaceProgress.Notice.NONE, rider.notice());
        assertEquals(5, rider.progress().nextGate());
        assertEquals(0, rider.progress().completedLaps());
    }

    private static void reachInteriorGate(RaceRoute route, RaceProgress progress) {
        var line = route.gates().getLast();
        sweepGate(progress, line, line.center(), 0);
        for (int index = 0; index < 5; index++) {
            var gate = route.gates().get(index);
            sweepGate(progress, gate, gate.center(), index + 1);
        }
        assertEquals(5, progress.nextGate());
    }

    private static void sweepGate(RaceProgress progress, RaceGate gate, Vec3 point, int tick) {
        Vec3 delta = gate.forward();
        progress.sweep(point.subtract(delta), point.add(delta), tick, tick + 1);
    }

    private static RaceAttempt.Effect ride(RaceAttempt attempt, RaceAttempt.Rider rider, Vec3 from, Vec3 to) {
        var delta = to.subtract(from);
        float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
        attempt.advance(List.of(rider));
        return attempt.apply(rider, new RaceBoard.Sample(attempt.elapsed(), 1, yaw, to,
                List.of(new RaceMotion(from, to, 0, 1)), true, false));
    }

    @Test
    void preservesTheApproachSideAcrossStationaryAndCoplanarPieces() {
        var rider = new RaceProgress(route());
        rider.sweep(v(2, 2), v(2, 4), 0, 1);
        rider.sweep(v(2, 8), v(2, 7), 1, 2);
        rider.sweep(v(2, 7), v(2, 7), 2, 3);
        rider.sweep(v(2, 7), v(2.5, 7), 3, 4);
        rider.sweep(v(2.5, 7), v(2.5, 8), 4, 5);
        assertEquals(0, rider.nextGate(), "touching and returning from downstream did not cross");
        assertEquals(RaceProgress.Notice.NONE, rider.notice());

        rider.sweep(v(2.5, 8), v(2.5, 7), 5, 6);
        rider.sweep(v(2.5, 7), v(2, 7), 6, 7);
        rider.sweep(v(2, 7), v(2, 6), 7, 8);
        assertEquals(RaceProgress.Notice.WRONG_WAY, rider.notice());
        rider.sweep(v(2, 6), v(2, 7), 8, 9);
        rider.sweep(v(2, 7), v(2.5, 7), 9, 10);
        rider.sweep(v(2.5, 7), v(2.5, 8), 10, 11);
        assertEquals(1, rider.nextGate(), "a genuine split forward crossing must still count");
        assertEquals(RaceProgress.Notice.NONE, rider.notice());
    }

    @Test
    void firstBendAxisSweepMustEndOnTheOtherSideToCount() {
        var route = new RilgarRaceInstallation().route();
        var rider = new RaceProgress(route);
        var line = route.gates().getLast();
        sweepGate(rider, line, line.center(), 0);

        // The last X and Z pieces of the recorded native tick straddle the bend's diagonal plane.
        var from = new Vec3(-33.064439106287416, 65, 48.70720324783367);
        var turn = new Vec3(-33.32498422224259, 65, 48.70720324783367);
        var end = new Vec3(-33.32498422224259, 65, 48.62526723415372);
        var across = new Vec3(-33.58756194769279, 65, 48.62526723415372);
        rider.sweepTick(List.of(new RaceMotion(from, turn, 0, .75), new RaceMotion(turn, end, .75, 1)), 1);
        assertEquals(0, rider.nextGate());
        assertEquals(RaceProgress.Notice.NONE, rider.notice());

        rider.sweepTick(List.of(new RaceMotion(end, across, 0, 1)), 2);
        assertEquals(1, rider.nextGate());
        assertEquals(RaceProgress.Notice.NONE, rider.notice());

        rider.sweepTick(List.of(new RaceMotion(across, end, 0, 1)), 3);
        assertEquals(1, rider.nextGate());
        assertEquals(RaceProgress.Notice.WRONG_WAY, rider.notice());
    }

    @Test
    void dropsAnUnknownApproachOnARecoveryOrDiscontinuousSweepAndStillChecksFiniteBounds() {
        var rider = new RaceProgress(route());
        rider.sweep(v(2, 2), v(2, 4), 0, 1);
        rider.sweep(v(2, 6), v(2, 7), 1, 2);
        rider.recovered(v(2, 7));
        rider.sweep(v(2, 7), v(2, 8), 2, 3);
        assertEquals(0, rider.nextGate(), "recovery onto the plane cannot supply an approach side");
        rider.sweep(v(2, 6), v(2, 7), 3, 4);
        rider.sweep(v(2.5, 7), v(2.5, 8), 4, 5);
        assertEquals(0, rider.nextGate(), "discontinuous position retained an approach side");
        rider.sweep(v(2, 6), v(2, 7), 5, 6);
        rider.sweep(v(2, 7), v(2, 8), 7, 8);
        assertEquals(0, rider.nextGate(), "a gap in the samples retained an approach side");
        rider.sweep(v(2, 6), v(2, 7), 8, 9);
        rider.sweep(v(2, 7), v(4.5, 7), 9, 10);
        rider.sweep(v(4.5, 7), v(4.5, 8), 10, 11);
        assertEquals(0, rider.nextGate(), "leaving the plane outside the gate width credited a crossing");
    }

    @Test
    void splitFinishKeepsThePreciseDepartureTime() {
        var template = route();
        var rider = new RaceProgress(new RaceRoute(template.gates(), template.legs(), 1, true));
        rider.sweep(v(2, 2), CIRCUIT.getFirst(), 0, 1);
        for (int i = 1; i < CIRCUIT.size() - 1; i++) {
            rider.sweep(CIRCUIT.get(i - 1), CIRCUIT.get(i), i, i + 1);
        }
        Vec3 line = CIRCUIT.get(9);
        assertFalse(rider.finished(), "being on the plane did not finish");
        rider.sweep(line, line, 10, 10.25);
        rider.sweep(line, CIRCUIT.getLast(), 10.25, 11);
        assertTrue(rider.finished());
        assertEquals(10.25, rider.finishTick());
    }

    @Test
    void rivalAlsoRejectsAPlaneTouchAndCreditsTheNextTrueCrossing() {
        var grid = List.of(v(2, 2), v(2, 4), v(5, 4), v(5, 8), v(2, 8), v(2, 7),
                v(2, 8), v(2, 6), v(2, 7), v(2, 8));
        var launch = grid.stream().map(point -> new RaceRival.Point(point, false)).toList();
        var rail = List.of(launch.getLast(), new RaceRival.Point(v(8, 8), false),
                new RaceRival.Point(v(8, 1), false));
        var pace = new RaceRival.Pace(1, 1, 1, 0, 0, 0, 0, 0, 1, 1, 1);
        var rival = new RaceRival(new RaceRival.Lane(0, 0, launch, rail, pace), route());
        for (int tick = 1; tick <= 15; tick++) rival.tick(tick, true, List.of());
        assertEquals(v(2, 8), rival.position());
        assertEquals(0, rival.progress().nextGate());
        assertEquals(RaceProgress.Notice.NONE, rival.progress().notice());
        for (int tick = 16; tick <= 19; tick++) rival.tick(tick, true, List.of());
        assertEquals(v(2, 8), rival.position());
        assertEquals(1, rival.progress().nextGate());
    }

    @Test
    void comparesSameTimeSweepsAndClipsRotatedPickupAxes() {
        var rider = new RaceMotion(v(-2, 0), v(2, 0), 0, 1);
        assertTrue(rider.contacts(new RaceMotion(v(0, -2), v(0, 2), 0, 1), .2, .4));
        assertFalse(rider.contacts(new RaceMotion(v(0, -2), v(0, 2), 0, 0.15), .2, .4));
        assertFalse(rider.contacts(new RaceMotion(new Vec3(0, 7, -2), new Vec3(0, 7, 2), 0, 1), .2, .4));
        var half = new Vec3(.25, .6, 2);
        var pickup = new RacePickup(v(0, 0), 90, half, half, true, 60, 40, 20);
        assertTrue(pickup.playerTouches(List.of(RaceMotion.stopped(v(1.75, 0))), false));
        assertFalse(pickup.playerTouches(List.of(RaceMotion.stopped(v(0, 1.75))), false));
        assertFalse(pickup.playerTouches(List.of(rider), true));
    }

    @Test
    void rivalStartsFromItsLanePacesDynamicallyAndFinishesWithTheSameGates() {
        var route = route();
        var points = CIRCUIT.subList(0, CIRCUIT.size() - 2).stream().map(feet -> new RaceRival.Point(feet, false)).toList();
        var launch = List.of(new RaceRival.Point(v(2, 2), false), points.getFirst());
        var pace = new RaceRival.Pace(.5, .9, .45, 12, 24, .1, -.15, .05, .07, .035, .08);
        assertTrue(pace.approach(.55, 20, false, false, 0) > pace.approach(.55, 20, false, true, 0));
        var rival = new RaceRival(new RaceRival.Lane(0, 0, launch, points, pace), route);
        for (int tick = 1; tick <= 250 && !rival.progress().finished(); tick++) rival.tick(tick, true, List.of());
        assertEquals(3, rival.progress().completedLaps());
        assertTrue(rival.progress().finishTick() < 250);
    }

    private static RaceRoute route() {
        var gates = List.of(gate(2, 7, 0, 1), gate(7, 8, 1, 0), gate(8, 4, 0, -1), gate(4, 1, -1, 0),
                gate(2, 3, 0, 1));
        var sections = new ArrayList<RaceRoute.Leg>();
        sections.add(RaceRoute.Leg.along(CIRCUIT.subList(0, 2)));
        sections.add(RaceRoute.Leg.along(CIRCUIT.subList(1, 4)));
        sections.add(RaceRoute.Leg.along(CIRCUIT.subList(3, 6)));
        sections.add(RaceRoute.Leg.along(CIRCUIT.subList(5, 8)));
        sections.add(RaceRoute.Leg.along(CIRCUIT.subList(7, 10)));
        return new RaceRoute(gates, sections, 3, true);
    }

    private static RaceGate gate(int x, int z, int dx, int dz) {
        return new RaceGate(v(x, z), new Vec3(dx, 0, dz), 1.7, 0.5, 2);
    }

    private static Vec3 v(double x, double z) {
        return new Vec3(x, 1, z);
    }
}
