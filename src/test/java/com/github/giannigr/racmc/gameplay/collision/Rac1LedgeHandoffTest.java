package com.github.giannigr.racmc.gameplay.collision;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeActor.Action;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeActor.Step;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeHandoff.Pose;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeHandoff.Scope;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class Rac1LedgeHandoffTest {
    private static final Scope SCOPE = new Scope(new Object(), new Object(), new Object());
    private static final Vec3 FEET = new Vec3(4, 70, 8);
    private static final Vec3 MOVE = new Vec3(0, .04, 0);
    private static final long TICK = 100;

    @Test
    void sealsOnlyTheFinalAppliedEndpointOncePerTick() {
        var handoff = new Rac1LedgeHandoff(SCOPE);
        var first = pose(TICK, FEET);
        var last = pose(TICK, FEET.add(MOVE));
        handoff.observe(first, 1, new Step(Action.GRAB, MOVE, null));
        assertTrue(handoff.finish(first, true).isEmpty());
        handoff.observe(first, 2, new Step(Action.HANG, Vec3.ZERO, null));
        handoff.observe(last, 3, new Step(Action.HANG, MOVE, null));
        handoff.observe(first, 3, new Step(Action.HANG, MOVE, null)); // Duplicate source step.
        var frame = handoff.finish(last, true).orElseThrow();
        assertEquals(last.feet(), frame.feet());
        assertEquals(TICK, frame.gameTime());
        assertEquals(3, frame.sourceStep());
        assertFalse(frame.released());
        assertTrue(handoff.finish(last, true).isEmpty());
        handoff.observe(last, 4, new Step(Action.CLIMB, MOVE, null)); // Finishing twice cannot publish twice.
        assertTrue(handoff.finish(last, true).isEmpty());

        var next = pose(TICK + 1, last.feet());
        handoff.observe(next, 5, new Step(Action.HANG, Vec3.ZERO, null));
        assertEquals(frame.epoch(), handoff.finish(next, true).orElseThrow().epoch());
        var replacement = new Rac1LedgeHandoff(SCOPE);
        replacement.observe(next, 5, new Step(Action.HANG, Vec3.ZERO, null));
        assertNotEquals(frame.epoch(), replacement.finish(next, true).orElseThrow().epoch());
    }

    @Test
    void releaseRetainsOnlyAnUnchangedEndpointOfAnAppliedMoveInThatTick() {
        var endpoint = pose(TICK, FEET);
        var release = new Step(Action.DROP, Vec3.ZERO, null);
        var handoff = observed(endpoint, Action.HANG, MOVE);
        handoff.observe(endpoint, 2, release);
        var frame = handoff.finish(endpoint, true).orElseThrow();
        assertTrue(frame.released());
        assertEquals(FEET, frame.feet());

        var stationary = observed(endpoint, Action.HANG, Vec3.ZERO);
        stationary.observe(endpoint, 2, release);
        assertTrue(stationary.finish(endpoint, true).isEmpty());

        var later = observed(endpoint, Action.HANG, MOVE);
        var nextTick = pose(TICK + 1, FEET);
        later.observe(nextTick, 2, release);
        assertTrue(later.finish(nextTick, true).isEmpty());

        var changed = observed(endpoint, Action.HANG, MOVE);
        var newFeet = pose(TICK, FEET.add(MOVE));
        changed.observe(newFeet, 2, release);
        assertTrue(changed.finish(newFeet, true).isEmpty());
    }

    @Test
    void terminalMoveIsReportedAsReleasedAndOrdinaryTravelSupersedesIt() {
        var endpoint = pose(TICK, FEET);
        var landed = new Pose(SCOPE, TICK, FEET, endpoint.body(), true);
        var landing = observed(landed, Action.LAND, MOVE);
        var frame = landing.finish(landed, true).orElseThrow();
        assertTrue(frame.onGround());
        assertTrue(frame.released());

        var clipped = observed(endpoint, Action.DROP, MOVE);
        assertTrue(clipped.finish(endpoint, true).orElseThrow().released());

        var resumed = observed(landed, Action.LAND, MOVE);
        resumed.observe(landed, 2, new Step(Action.ORDINARY, Vec3.ZERO, null));
        assertTrue(resumed.finish(landed, true).isEmpty());
    }

    @Test
    void staleTickOrDifferentBoundObjectsOrBodyCannotUseAFrame() {
        var endpoint = pose(TICK, FEET);
        var handoff = observed(endpoint, Action.HANG, MOVE);
        assertTrue(handoff.finish(pose(TICK - 1, FEET), true).isEmpty());
        assertTrue(handoff.finish(pose(TICK + 1, FEET), true).isEmpty());

        var newLevel = new Scope(new Object(), SCOPE.connection(), SCOPE.admission());
        var newConnection = new Scope(SCOPE.level(), new Object(), SCOPE.admission());
        var newAdmission = new Scope(SCOPE.level(), SCOPE.connection(), new Object());
        var lostAdmission = new Scope(SCOPE.level(), SCOPE.connection(), null);
        for (var scope : List.of(newLevel, newConnection, newAdmission, lostAdmission)) {
            var old = observed(endpoint, Action.HANG, MOVE);
            var mismatched = new Pose(scope, TICK, FEET, endpoint.body(), false);
            assertTrue(old.finish(mismatched, true).isEmpty());
            assertTrue(old.finish(endpoint, true).isEmpty());
        }

        assertTrue(observed(endpoint, Action.HANG, MOVE).finish(pose(TICK, FEET.add(MOVE)), true).isEmpty());
        var crouched = new Pose(SCOPE, TICK, FEET, endpoint.body().contract(0, .3, 0), false);
        assertTrue(observed(endpoint, Action.HANG, MOVE).finish(crouched, true).isEmpty());
    }

    @Test
    void pendingTeleportAtFinishConsumesTheCandidateWithoutPublishingIt() {
        var endpoint = pose(TICK, FEET);
        var handoff = observed(endpoint, Action.HANG, MOVE);
        // The real driver's competing() predicate includes the connection's awaiting-teleport state.
        assertTrue(handoff.finish(endpoint, false).isEmpty());
        assertTrue(handoff.finish(endpoint, true).isEmpty());
    }

    @Test
    void competingOrUnavailableStepOrRevocationDuringMoveClosesTheTick() {
        var endpoint = pose(TICK, FEET);
        for (var action : List.of(Action.YIELDED, Action.UNAVAILABLE)) {
            var handoff = observed(endpoint, Action.HANG, MOVE);
            handoff.observe(endpoint, 2, new Step(action, Vec3.ZERO, null));
            handoff.observe(endpoint, 3, new Step(Action.HANG, Vec3.ZERO, null));
            assertTrue(handoff.finish(endpoint, true).isEmpty());
        }

        var revokedDuringMove = observed(endpoint, Action.HANG, MOVE);
        revokedDuringMove.suppress(TICK);
        revokedDuringMove.observe(endpoint, 2, new Step(Action.DROP, MOVE, null));
        assertTrue(revokedDuringMove.finish(endpoint, true).isEmpty());
        var nextTick = pose(TICK + 1, FEET);
        revokedDuringMove.observe(nextTick, 3, new Step(Action.HANG, Vec3.ZERO, null));
        assertTrue(revokedDuringMove.finish(nextTick, true).isPresent());
    }

    private static Rac1LedgeHandoff observed(Pose endpoint, Action action, Vec3 accepted) {
        var handoff = new Rac1LedgeHandoff(SCOPE);
        handoff.observe(endpoint, 1, new Step(action, accepted, null));
        return handoff;
    }

    private static Pose pose(long tick, Vec3 feet) {
        return new Pose(SCOPE, tick, feet, new AABB(-.3, 0, -.3, .3, 1.8, .3).move(feet), false);
    }
}
