package com.github.giannigr.racmc.gameplay.race;

import static com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform.sourceToWorld;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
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

        sweepGate(rider, gate, gatePoint(gate, 0, 75.1), 6);
        assertEquals(5, rider.nextGate(), "above the ramp ceiling");
        sweepGate(rider, gate, gatePoint(gate, -7.6, 70.6), 7);
        assertEquals(5, rider.nextGate(), "outside the ramp width and above the road opening");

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
    void narrowWestAndLowerTunnelCreditBothSupportedDecks() {
        var route = new RilgarRaceInstallation().route();
        // These are adjacent sections of the authored upper decks, not points derived from the gate boxes.
        assertAlternateCrossing(route, 1, sourceToWorld(108.55, 266.75, 76), sourceToWorld(98.3, 273.05, 74.21));
        assertAlternateCrossing(route, 3, sourceToWorld(97.85, 418.15, 76), sourceToWorld(101.75, 429.6, 76.43));
    }

    @Test
    void narrowWestCreditsAirborneLinesNearBothExtendedEdgesBeforeTheyLand() {
        var route = new RilgarRaceInstallation().route();
        var gate = route.gates().get(1);
        // R43 lower-road edges project to about -2.89/+2.93; the upper deck cuts the plane
        // at +3.21 to +8.74. Each example needs the wider timing window before rejoining its deck.
        assertDriftsBackAfterCrossing(route, 1, -7.3, 61.2, -2, 59);
        assertDriftsBackAfterCrossing(route, 1, 7.35, 61.2, 2, 59);
        assertDriftsBackAfterCrossing(route, 1, 13.15, 66, 6.228, 64.666);

        var rider = riderApproaching(route, 1);
        sweepGate(rider, gate, gatePoint(gate, -7.5, 61.2), 2);
        assertEquals(1, rider.nextGate(), "outside the road's right edge");
        sweepGate(rider, gate, gatePoint(gate, 7.55, 61.2), 3);
        assertEquals(1, rider.nextGate(), "outside the road's left edge");
        sweepGate(rider, gate, gatePoint(gate, 13.35, 66), 4);
        assertEquals(1, rider.nextGate(), "outside the upper deck's left edge");
    }

    @Test
    void tallerRampWindowCreditsRiderAndRivalButRejectsHighReverseAndSkippedCrossings() {
        var route = new RilgarRaceInstallation().route();
        var gate = route.gates().get(5);
        // Interior's ramp timing window used to stop at -5.5 laterally and Y=71.
        Vec3 crossing = gatePoint(gate, -7.4, 74.9);
        var delta = gate.forward().scale(.15);
        Vec3 before = crossing.subtract(delta);
        Vec3 after = crossing.add(delta);
        var rider = riderApproaching(route, 5);
        sweepGate(rider, gate, gatePoint(gate, -7.4, 75.1), 6);
        assertEquals(5, rider.nextGate());
        rider.sweep(after, before, 7, 8);
        assertEquals(RaceProgress.Notice.WRONG_WAY, rider.notice());
        assertEquals(5, rider.nextGate());
        rider.sweep(before, after, 8, 9);
        assertEquals(6, rider.nextGate());

        var skipped = riderApproaching(route, 4);
        skipped.sweep(before, after, 6, 7);
        assertEquals(RaceProgress.Notice.MISSED_GATE, skipped.notice());
        assertEquals(4, skipped.nextGate());

        var pace = new RaceRival.Pace(.4, .4, .4, 0, 0, 0, 0, 0, .4, .4, .4);
        var start = new RaceRival.Point(before, true);
        var end = new RaceRival.Point(after, true);
        var rejoin = new RaceRival.Point(gatePoint(gate, -2, 66).add(gate.forward().scale(8)), true);
        var rival = new RaceRival(new RaceRival.Lane(0, 0, List.of(start, end),
                List.of(end, rejoin, start), pace), route);
        creditThrough(route, rival.progress(), 5);
        rival.tick(7, false, List.of());
        rival.tick(8, false, List.of());
        assertEquals(rider.nextGate(), rival.progress().nextGate());
    }

    @Test
    void tallerInteriorRoadCreditsAnAirborneLineOutsideTheRamp() {
        var route = new RilgarRaceInstallation().route();
        var gate = route.gates().get(5);
        // Beyond the old road edge and ceiling, laterally clear of the alternate opening.
        var rider = riderApproaching(route, 5);
        sweepGate(rider, gate, gatePoint(gate, 10.35, 68.95), 6);
        assertEquals(5, rider.nextGate(), "above the enlarged road ceiling");
        sweepGate(rider, gate, gatePoint(gate, 10.35, 68.75), 7);
        assertEquals(6, rider.nextGate(), "inside the enlarged road window");
    }

    @Test
    void rockingAtExtendedFinishEdgeCanArmButCannotEarnAnyLaps() {
        var route = new RilgarRaceInstallation().route();
        var line = route.gates().getLast();
        var crossing = gatePoint(line, 10.35, 67.7); // Near the 4.5-block margin on the survey's left edge.
        var delta = line.forward().scale(.25);
        var from = crossing.subtract(delta);
        var to = crossing.add(delta);
        var progress = new RaceProgress(route);
        progress.sweepTick(List.of(new RaceMotion(from, to, 0, .5), new RaceMotion(to, from, .5, 1)), 0);
        assertEquals(route.gates().size() - 1, progress.nextGate(), "same-tick straddle must cancel");
        for (int tick = 1; tick <= 7; tick += 2) {
            progress.sweep(from, to, tick, tick + 1);
            progress.sweep(to, from, tick + 1, tick + 2);
        }
        assertEquals(0, progress.nextGate(), "the initial forward pass only arms the race");
        assertEquals(0, progress.completedLaps());
    }

    private static void assertDriftsBackAfterCrossing(RaceRoute route, int index, double lateral, double airY,
                                                      double landingLateral, double landingY) {
        var gate = route.gates().get(index);
        var crossing = gatePoint(gate, lateral, airY);
        var before = crossing.subtract(gate.forward().scale(.24));
        var after = crossing.add(gate.forward().scale(.24));
        var landing = gatePoint(gate, landingLateral, landingY).add(gate.forward().scale(8));
        var rider = riderApproaching(route, index);
        rider.sweepTick(List.of(new RaceMotion(before, after, 0, 1)), 2);
        assertEquals(index + 1, rider.nextGate(), "credit occurs on the airborne crossing, before landing");
        for (int step = 0; step < 16; step++) {
            rider.sweep(after.lerp(landing, step / 16.0), after.lerp(landing, (step + 1) / 16.0),
                    step + 3, step + 4);
        }
        assertEquals(index + 1, rider.nextGate());
    }

    private static Vec3 gatePoint(RaceGate gate, double left, double worldY) {
        var center = gate.center();
        var forward = gate.forward();
        return new Vec3(center.x + left * forward.z, worldY, center.z - left * forward.x);
    }

    @Test
    void upperWestAndReturnJumpLinesCreditTheirOwnCheckpoint() {
        var route = new RilgarRaceInstallation().route();
        // Short airborne samples along the ramp-to-high-west, high-west-to-north,
        // and upper-return-to-landing directions respectively.
        assertAlternateCrossing(route, 2, sourceToWorld(72.5, 332.5, 77.5), sourceToWorld(74.5, 338, 79.8));
        assertAlternateCrossing(route, 4, sourceToWorld(149.6, 458.2, 77.5), sourceToWorld(157, 454.9, 75.5));
        assertAlternateCrossing(route, 7, sourceToWorld(287.05, 344.7, 81.35), sourceToWorld(285.2, 342, 83.5));
    }

    @Test
    void alternateCrossingsKeepTheGapWrongSideAndVerticalLimitsClosed() {
        var route = new RilgarRaceInstallation().route();
        var narrow = route.gates().get(1);
        var rider = riderApproaching(route, 1);
        Vec3 from = sourceToWorld(108.55, 266.75, 76);
        Vec3 to = sourceToWorld(98.3, 273.05, 74.21);
        sweepGate(rider, narrow, gatePoint(narrow, 4, 64.2), 2);
        assertEquals(1, rider.nextGate(), "the two Narrow West decks must retain their vertical gap");
        sweepGate(rider, narrow, gatePoint(narrow, 4, 73.35), 3);
        assertEquals(1, rider.nextGate(), "above the enlarged offset deck");
        sweepGate(rider, narrow, gatePoint(narrow, -6, 64.7), 4);
        assertEquals(1, rider.nextGate(), "must not mirror an offset opening on the other side");

        rider.sweep(to, from, 5, 6);
        assertEquals(RaceProgress.Notice.WRONG_WAY, rider.notice());
        assertEquals(1, rider.nextGate());
        // A recovery past the plane, followed by forward motion, cannot authorize a crossing.
        rider.recovered(to);
        rider.sweep(to, to.add(narrow.forward()), 6, 7);
        assertEquals(1, rider.nextGate());
        assertEquals(RaceProgress.Notice.NONE, rider.notice());

        var tunnel = route.gates().get(3);
        var tunnelRider = riderApproaching(route, 3);
        sweepGate(tunnelRider, tunnel, gatePoint(tunnel, 0, 63.5), 4);
        assertEquals(3, tunnelRider.nextGate(), "the lower-to-upper gap is not a continuous tall gate");
        sweepGate(tunnelRider, tunnel, gatePoint(tunnel, 0, 73.6), 5);
        assertEquals(3, tunnelRider.nextGate(), "above the enlarged tunnel shortcut opening");
        sweepGate(tunnelRider, tunnel, gatePoint(tunnel, 0, 73.4), 6);
        assertEquals(4, tunnelRider.nextGate(), "the taller upper opening still credits an airborne crossing");
    }

    @Test
    void alternateCrossingStillRequiresARealSweepOnCourse() {
        var course = new RilgarRaceInstallation();
        var route = course.route();
        var gate = route.gates().get(1);
        var rider = new RaceAttempt.Rider(route);
        creditThrough(route, rider.progress(), 1);
        var from = sourceToWorld(108.55, 266.75, 76);
        var to = sourceToWorld(98.3, 273.05, 74.21);
        double approach = gate.signedDistance(from);
        Vec3 crossing = from.lerp(to, approach / (approach - gate.signedDistance(to)));
        Vec3 before = crossing.subtract(gate.forward().scale(.2));
        Vec3 after = crossing.add(gate.forward().scale(.2));

        rider.progress().sweepTick(List.of(new RaceMotion(before, after, 0, .5),
                new RaceMotion(after, before, .5, 1)), 2);
        assertEquals(1, rider.progress().nextGate(), "a same-tick hop across and back cannot gain a gate");

        var attempt = new RaceAttempt(course, List.of());
        var field = List.of(rider);
        var outside = new Vec3(after.x, 106, after.z);
        attempt.advance(field);
        assertTrue(attempt.apply(rider, new RaceBoard.Sample(attempt.elapsed(), 1, 0, outside,
                List.of(new RaceMotion(before, after, 0, .5), new RaceMotion(after, outside, .5, 1)),
                false, false)).recover());
        assertEquals(1, rider.progress().nextGate(), "an out-of-bounds tick cannot credit its crossings");
        rider.recovered(before);
        attempt.advance(field);
        assertFalse(attempt.apply(rider, new RaceBoard.Sample(attempt.elapsed(), 1, 0, after,
                List.of(new RaceMotion(before, after, 0, 1)), false, false)).recover());
        assertEquals(2, rider.progress().nextGate(), "a valid sweep after recovery can still earn the gate");
    }

    @Test
    void liveStandingsUseAlternateCreditBeforeDistanceAndCannotFarmTheFinish() {
        var course = new RilgarRaceInstallation();
        var route = course.route();
        var attempt = new RaceAttempt(course, List.of());
        var rider = new RaceAttempt.Rider(route);
        var opponent = new RaceAttempt.Rider(route);
        var field = List.of(rider, opponent);
        creditThrough(route, rider.progress(), 1);
        creditThrough(route, opponent.progress(), 1);
        Vec3 from = sourceToWorld(108.55, 266.75, 76);
        Vec3 to = sourceToWorld(98.3, 273.05, 74.21);
        rider.progress().sweep(from, to, 2, 3);
        opponent.progress().sweep(from.add(0, 9, 0), to.add(0, 9, 0), 2, 3);
        var west = route.gates().get(2);
        opponent.progress().sweep(to, west.center(), 3, 4);
        assertEquals(1, attempt.place(rider.progress(), field), "the upper road credited Narrow West");
        assertEquals(2, attempt.place(opponent.progress(), field), "the missed gate keeps the opponent behind");

        var line = route.gates().getLast();
        Vec3 beforeLine = line.center().subtract(line.forward());
        Vec3 afterLine = line.center().add(line.forward());
        for (int tick = 4; tick < 10; tick += 2) {
            rider.progress().sweep(beforeLine, afterLine, tick, tick + 1);
            rider.progress().sweep(afterLine, beforeLine, tick + 1, tick + 2);
        }
        assertEquals(0, rider.progress().completedLaps());
        assertEquals(2, rider.progress().nextGate(), "repeat finish crossings cannot replace the rest of the circuit");
    }

    @Test
    void fittedRivalsStillCreditThreeLowerRoadLapsAndFinishInTickOrder() {
        var course = new RilgarRaceInstallation();
        var rivals = course.rivals().stream().map(lane -> new RaceRival(lane, course.route())).toList();
        for (int tick = 1; tick <= 5000 && rivals.stream().anyMatch(rival -> !rival.progress().finished()); tick++) {
            for (var rival : rivals) rival.tick(tick, true, course.pickups());
        }
        for (var rival : rivals) {
            assertEquals(3, rival.progress().completedLaps(), "rival " + rival.number());
        }
        var standings = rivals.stream().map(RaceRival::progress).sorted(RaceProgress::compare).toList();
        for (int place = 1; place < standings.size(); place++) {
            assertTrue(standings.get(place - 1).finishTick() < standings.get(place).finishTick());
        }
    }

    private static void assertAlternateCrossing(RaceRoute route, int index, Vec3 from, Vec3 to) {
        RaceGate gate = route.gates().get(index);
        double approach = gate.signedDistance(from);
        double departure = gate.signedDistance(to);
        assertTrue(approach < 0 && departure > 0, "test line must cross gate " + index + " forward");
        Vec3 crossing = from.lerp(to, approach / (approach - departure));
        var upperOnly = new RaceGate(gate.center(), gate.forward(), gate.alternate(), null);
        assertTrue(upperOnly.withinBounds(crossing), "test must cross the shortcut opening at gate " + index);
        if (index == 1 || index == 3) {
            var roadOnly = new RaceGate(gate.center(), gate.forward(), gate.road(), null);
            assertFalse(roadOnly.withinBounds(crossing), "test must use the separate upper deck at gate " + index);
        }

        var alternateRider = riderApproaching(route, index);
        alternateRider.sweep(from, to, index + 1, index + 2);
        assertEquals(index + 1, alternateRider.nextGate(), "alternate line at gate " + index);
        assertEquals(RaceProgress.Notice.NONE, alternateRider.notice());

        var roadRider = riderApproaching(route, index);
        sweepGate(roadRider, gate, gate.center(), index + 1);
        assertEquals(index + 1, roadRider.nextGate(), "the lower road must continue to count at gate " + index);
    }

    private static RaceProgress riderApproaching(RaceRoute route, int index) {
        var progress = new RaceProgress(route);
        creditThrough(route, progress, index);
        return progress;
    }

    private static void creditThrough(RaceRoute route, RaceProgress progress, int nextGate) {
        var line = route.gates().getLast();
        sweepGate(progress, line, line.center(), 0);
        for (int index = 0; index < nextGate; index++) {
            var gate = route.gates().get(index);
            sweepGate(progress, gate, gate.center(), index + 1);
        }
        assertEquals(nextGate, progress.nextGate());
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
        creditThrough(route, progress, 5);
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
    void grazingAnAirHoopUsesBoardAndRiderContactWithoutTurningPadsIntoAirPickups() {
        var half = new Vec3(2, 2, .4);
        var hoop = new RacePickup(new Vec3(0, 4, 0), 90, half, half, false, 60, 40, 20);
        var pad = new RacePickup(hoop.center(), hoop.yaw(), half, half, true, 60, 40, 20);
        var grazingBoard = List.of(new RaceMotion(new Vec3(-2, 4, 2.25), new Vec3(2, 4, 2.25), 0, 1));
        var grazingRider = List.of(new RaceMotion(new Vec3(-2, 1, 0), new Vec3(2, 1, 0), 0, 1));
        var outside = List.of(new RaceMotion(new Vec3(-2, 4, 2.6), new Vec3(2, 4, 2.6), 0, 1));
        assertTrue(hoop.playerTouches(grazingBoard, true));
        assertTrue(hoop.playerTouches(grazingRider, true));
        assertFalse(hoop.playerTouches(outside, true));
        assertFalse(pad.playerTouches(grazingBoard, true));
        assertFalse(pad.playerTouches(grazingBoard, false));
    }

    @Test
    void boardWidthCreditsAGrazedCheckpointWithoutCreditingAReverseOrSkippedGate() {
        var rider = new RaceAttempt.Rider(route()).progress();
        rider.sweep(v(2, 2), v(2, 4), 0, 1);
        rider.sweep(v(6, 9.9), v(8, 9.9), 1, 2);
        assertEquals(RaceProgress.Notice.MISSED_GATE, rider.notice());
        rider.sweep(v(3.9, 8), v(3.9, 6), 2, 3);
        assertEquals(RaceProgress.Notice.WRONG_WAY, rider.notice());
        assertEquals(0, rider.nextGate());
        rider.sweep(v(4.2, 6), v(4.2, 8), 3, 4);
        assertEquals(0, rider.nextGate());
        rider.sweep(v(3.9, 6), v(3.9, 8), 4, 5);
        assertEquals(1, rider.nextGate());
        assertEquals(RaceProgress.Notice.NONE, rider.notice());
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
