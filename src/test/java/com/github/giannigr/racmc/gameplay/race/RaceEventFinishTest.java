package com.github.giannigr.racmc.gameplay.race;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class RaceEventFinishTest {
    @Test
    void suppliedCoursesUseTheirOwnOrderLapCountAndFinishPolicy() {
        UUID twoLapRun = UUID.randomUUID();
        UUID oneLapRun = UUID.randomUUID();
        var awards = new ArrayList<UUID>();
        var east = eastCourse((player, runId, place) -> {
            awards.add(runId);
            return new RaceCourse.Payout(RaceView.Prize.PAID, place == 1 ? 2000 : 500);
        });
        var west = new Course(level("west"), new RaceRoute(
                List.of(gate(6, -1), gate(2, -1), gate(-2, -1)),
                List.of(leg(8, 6), leg(6, 2), leg(2, -2)), 1, false), p(8), (player, runId, place) -> {
                    awards.add(runId);
                    return RaceCourse.Payout.NONE;
                });
        var eastRun = new RaceAttempt(east, List.of());
        var westRun = new RaceAttempt(west, List.of());
        var eastRider = new RaceAttempt.Rider(east.route());
        var westRider = new RaceAttempt.Rider(west.route());
        var eastField = List.of(eastRider);
        var westField = List.of(westRider);

        move(eastRun, eastField, p(0), p(3)); // x=2 is first, heading east.
        move(westRun, westField, p(8), p(5)); // x=6 is first, heading west.
        assertEquals(1, eastRider.progress().nextGate());
        assertEquals(1, westRider.progress().nextGate());
        move(eastRun, eastField, p(3), p(11));
        move(westRun, westField, p(5), p(-3));

        assertEquals(1, eastRider.progress().completedLaps());
        assertNull(eastRun.finish(eastRider, eastField), "east needs another lap");
        assertEquals(1, westRider.progress().completedLaps());
        assertEquals(1.875, westRider.progress().finishTick());
        var westResult = westRun.finish(westRider, westField);
        assertNotNull(westResult);
        assertEquals(1, westResult.place());
        assertEquals(List.of(), awards, "the policy should run only at settlement");
        // These supplied policies only record the run and result; they need no native rider.
        assertEquals(RaceCourse.Payout.NONE, westResult.award(null, oneLapRun));

        returnToStart(eastRun, eastField);
        move(eastRun, eastField, p(0), p(11));
        assertEquals(2, eastRider.progress().completedLaps());
        assertEquals(5 + 10.0 / 11, eastRider.progress().finishTick());
        var eastResult = eastRun.finish(eastRider, eastField);
        assertNotNull(eastResult);
        assertEquals(1, eastResult.place());
        assertEquals(new RaceCourse.Payout(RaceView.Prize.PAID, 2000), eastResult.award(null, twoLapRun));
        assertEquals(List.of(oneLapRun, twoLapRun), awards);
    }

    @Test
    void wrongOrderReverseRecoveryAndAbandonmentCannotConfirmAFinish() {
        var course = eastCourse((player, runId, place) -> fail("invalid result was awarded"));
        var attempt = new RaceAttempt(course, List.of());
        var rider = new RaceAttempt.Rider(course.route());
        var field = List.of(rider);

        move(attempt, field, p(0), p(0).add(0, 0, 5));
        move(attempt, field, p(0).add(0, 0, 5), p(4).add(0, 0, 5));
        move(attempt, field, p(4).add(0, 0, 5), p(4));
        move(attempt, field, p(4), p(11)); // Skip x=2, cross x=6 and the line.
        assertEquals(RaceProgress.Notice.MISSED_GATE, rider.notice());
        assertEquals(0, rider.progress().nextGate());
        assertNull(attempt.finish(rider, field));

        move(attempt, field, p(11), p(0));
        assertEquals(RaceProgress.Notice.WRONG_WAY, rider.notice());
        assertEquals(0, rider.progress().completedLaps());
        assertNull(attempt.finish(rider, field));

        rider.recovered(p(3));
        move(attempt, field, p(3), p(11));
        assertEquals(0, rider.progress().nextGate(), "recovery beyond x=2 cannot credit that gate");
        assertNull(attempt.finish(rider, field));

        returnToStart(attempt, field);
        move(attempt, field, p(0), p(11));
        returnToStart(attempt, field);
        move(attempt, field, p(0), p(11));
        assertTrue(rider.progress().finished());
        assertNull(attempt.finish(rider, List.of()), "a rider removed from the field cannot settle a finish");
    }

    @Test
    void sameTickEqualCrossingsTieAndTheLaterFractionPlacesThird() {
        var awardPlaces = new ArrayList<Integer>();
        var course = eastCourse((player, runId, place) -> {
            awardPlaces.add(place);
            return RaceCourse.Payout.NONE;
        });
        var attempt = new RaceAttempt(course, List.of());
        var late = new RaceAttempt.Rider(course.route());
        var first = new RaceAttempt.Rider(course.route());
        var tie = new RaceAttempt.Rider(course.route());
        var field = List.of(late, first, tie);
        move(attempt, field, p(0), p(11));
        returnToStart(attempt, field);
        move(attempt, field, p(0), p(7));

        attempt.advance(field);
        apply(attempt, late, p(7), p(10.5));
        apply(attempt, first, p(7), p(11));
        apply(attempt, tie, p(7), p(11));
        assertEquals(first.progress().finishTick(), tie.progress().finishTick());
        assertTrue(first.progress().finishTick() < late.progress().finishTick());
        var run = UUID.randomUUID();
        for (var rider : field) attempt.finish(rider, field).award(null, run);
        assertEquals(List.of(3, 1, 1), awardPlaces);
    }

    private static Course eastCourse(RaceCourse.FinishPolicy policy) {
        return new Course(level("east"), new RaceRoute(List.of(gate(2, 1), gate(6, 1), gate(10, 1)),
                List.of(leg(0, 2), leg(2, 6), leg(6, 10)), 2, false), p(0), policy);
    }

    private static void returnToStart(RaceAttempt attempt, List<RaceAttempt.Rider> field) {
        Vec3 aroundFinish = p(11).add(0, 0, 5);
        Vec3 aroundStart = p(0).add(0, 0, 5);
        move(attempt, field, p(11), aroundFinish);
        move(attempt, field, aroundFinish, aroundStart);
        move(attempt, field, aroundStart, p(0));
    }

    private static void move(RaceAttempt attempt, List<RaceAttempt.Rider> field, Vec3 from, Vec3 to) {
        attempt.advance(field);
        for (var rider : field) apply(attempt, rider, from, to);
    }

    private static void apply(RaceAttempt attempt, RaceAttempt.Rider rider, Vec3 from, Vec3 to) {
        var sample = new RaceBoard.Sample(attempt.elapsed(), 1, 0, to,
                List.of(new RaceMotion(from, to, 0, 1)), false, false);
        assertFalse(attempt.apply(rider, sample).recover());
    }

    private static RaceGate gate(double x, int direction) {
        return new RaceGate(p(x), new Vec3(direction, 0, 0), 1, 0, 2);
    }

    private static RaceRoute.Leg leg(double from, double to) {
        return RaceRoute.Leg.along(List.of(p(from), p(to)));
    }

    private static Vec3 p(double x) { return new Vec3(x, 1, 0); }

    private static ResourceKey<Level> level(String name) {
        return ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("fixture", name));
    }

    private record Course(ResourceKey<Level> level, RaceRoute route, Vec3 gridFeet,
                          FinishPolicy finishPolicy) implements RaceCourse {
        @Override public Pose entry() { return start(); }
        @Override public Pose start() { return new Pose(gridFeet, 0); }
        @Override public List<Pose> grid() { return List.of(start()); }
        @Override public Pose exit() { return start(); }
        @Override public List<RaceRival.Lane> rivals() { return List.of(); }
        @Override public List<RacePickup> pickups() { return List.of(); }
        @Override public List<Pose> recovery(int nextGate, Vec3 rider) { return List.of(); }
        @Override public boolean ready(ServerLevel level, Pose pose) { return true; }
        @Override public boolean outOfBounds(Vec3 feet) { return false; }
    }
}
