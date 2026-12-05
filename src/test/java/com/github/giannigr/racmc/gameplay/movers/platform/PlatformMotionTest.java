package com.github.giannigr.racmc.gameplay.movers.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLiftRoutes;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class PlatformMotionTest {
    @Test
    void runtimeInterpolationAndActivationComeFromAuthoredData() {
        var route = new PlatformRoute(42, 651, 1, .1, 40, 4, 8, PlatformRoute.Activation.CYCLIC,
                false, 0, List.of(Vec3.ZERO, new Vec3(4, 0, 0), new Vec3(4, 0, 3)),
                List.of(0d, .25, 1d));
        assertEquals(new Vec3(2, 0, 0), route.at(.125));
        assertEquals(new Vec3(4, 0, 1.5), route.at(.625));
        var home = PlatformMotion.atHome(route);
        assertEquals(Vec3.ZERO, route.at(home.progress()));
        for (int i = 0; i < 4; i++) home = home.demand(route, false, false, false);
        var moving = home.demand(route, false, false, false).advance(route);
        assertEquals(1, moving.direction());
        assertEquals(.025, moving.progress());
    }

    @Test
    void aridiaLiftsStartAtTheUpperStopAndHonorCallsInBothDirections() {
        for (var lift : AridiaLiftRoutes.ALL) {
            var home = PlatformMotion.atHome(lift);
            assertEquals(lift.stop(true), lift.at(home.progress()));
            assertTrue(home.armed());
            var descending = home.demand(lift, false, false, true);
            assertEquals(-1, descending.direction());
            assertEquals(home.progress(), PlatformMotion.load(descending.save(), lift).progress());
            int travel = 0;
            while (descending.direction() != 0 && travel <= lift.travelTicks() + 10) {
                descending = descending.advance(lift);
                travel++;
            }
            assertEquals(lift.travelTicks() + 10, travel);
            assertEquals(lift.stop(false), lift.at(descending.progress()));
            assertEquals(1, descending.demand(lift, false, false, true).direction());
        }
    }

    @Test
    void craterRequiresRearmOrCallAndReachesBothAuthoredStops() {
        var lift = PlatformRoute.CRATER;
        var resting = new PlatformMotion(0, 0, 0, false, 0);
        assertEquals(resting, resting.demand(lift, false, true, false));
        var primed = resting.demand(lift, true, false, false);
        assertTrue(primed.armed());
        var riding = primed.demand(lift, false, true, false);
        assertFalse(riding.armed());
        assertEquals(1, riding.direction());

        int ticks = 0;
        while (riding.direction() != 0 && ticks < 100) {
            riding = riding.advance(lift);
            ticks++;
        }
        assertEquals(90, ticks);
        assertEquals(lift.stop(true), lift.at(riding.progress()));
        assertEquals(14.25, lift.stop(false).y - lift.stop(true).y);
        assertEquals(5, riding.ticksLeft());
        var called = riding.demand(lift, false, false, true);
        assertEquals(-1, called.direction());
        assertEquals(4, called.ticksLeft());
        assertEquals(1, called.progress());
        assertEquals(-1, called.demand(lift, false, false, false).direction());
    }

    @Test
    void allSevenPistonsCycleWithTheirOwnAuthoredHomeAndPeriod() {
        assertEquals(8, PlatformRoute.ALL.size());
        for (var route : PlatformRoute.ALL) {
            if (!route.cyclic()) continue;
            var motion = PlatformMotion.atHome(route);
            assertEquals(40, motion.ticksLeft());
            assertEquals(route.stop(false), route.at(motion.progress()));
            for (int i = 0; i < 40; i++) motion = motion.demand(route, false, false, false);
            motion = motion.demand(route, false, false, false);
            assertEquals(1, motion.direction());
            for (int i = 0; i < route.travelTicks(); i++) motion = motion.advance(route);
            assertEquals(route.stop(true), route.at(motion.progress()));
            assertEquals(0, motion.direction());
            assertEquals(40, motion.ticksLeft());
        }
    }

    @Test
    void obstructionAndRestartHoldExactProgressWithoutStoredVelocity() {
        var lift = PlatformRoute.CRATER;
        var moving = new PlatformMotion(.62, 1, 0, false, .0125);
        var blocked = moving.blocked(lift);
        assertEquals(moving.progress(), blocked.progress());
        assertEquals(lift.obstructedTicks(), blocked.ticksLeft());
        assertEquals(blocked, PlatformMotion.load(blocked.save(), lift));
        assertEquals(0, PlatformMotion.load(moving.save(), lift).speed());
        var invalid = new CompoundTag();
        invalid.putDouble("Progress", Double.NaN);
        assertEquals(PlatformMotion.atHome(lift), PlatformMotion.load(invalid, lift));
    }

    @Test
    void sweptBodiesDetectTunnelingAndIgnoreFlushOrDiagonalNearMisses() {
        AABB deck = new AABB(0, 0, 0, 1, 1, 1);
        assertTrue(PlatformSweep.hits(deck, new Vec3(4, 0, 4), new AABB(2, 0, 2, 2.01, 1, 2.01)));
        assertFalse(PlatformSweep.hits(deck, new Vec3(4, 0, 4), new AABB(2, 0, 4, 2.01, 1, 4.01)));
        assertFalse(PlatformSweep.hits(deck, new Vec3(4, 0, 0), new AABB(0, -1, 0, 8, 0, 1)));
        assertTrue(PlatformSweep.hits(deck, new Vec3(0, -.125, 0), new AABB(0, -1, 0, 8, 0, 1)));
    }

    @Test
    void horizontalPushAllowsAuthoredHeightDriftWithoutTurningLiftTravelIntoASidePush() {
        assertTrue(PlatformSweep.lateral(new Vec3(.04, 0, -.02)));
        assertTrue(PlatformSweep.lateral(new Vec3(0, .00001, .04)));
        assertFalse(PlatformSweep.lateral(new Vec3(.04, -.01, 0)));
        assertFalse(PlatformSweep.lateral(new Vec3(0, .04, 0)));
        assertFalse(PlatformSweep.lateral(Vec3.ZERO));
    }

    @Test
    void onlyOrderedAcknowledgementsRetireEarlierMovement() {
        var frames = new PlatformCarryFrames();
        var step = new Vec3(.25, -.125, 0);
        long first = frames.add(step);
        long second = frames.add(step);
        frames.acknowledge(second);
        assertEquals(step.scale(2), frames.offset());
        frames.acknowledge(first);
        frames.acknowledge(first);
        assertEquals(step, frames.offset());
        frames.acknowledge(second);
        assertEquals(Vec3.ZERO, frames.offset());
        for (int i = 0; i < 16; i++) frames.add(step);
        assertFalse(frames.hasCapacity());
        frames.clear();
        assertTrue(frames.hasCapacity());
        long following = frames.add(step);
        frames.acknowledge(second);
        assertTrue(following > second);
        assertEquals(step, frames.offset());
    }
}
