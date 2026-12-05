package com.github.giannigr.racmc.gameplay.hoverboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class RiderTrackingTest {
    @Test void healthyConsecutiveLocalSamplesRemoveTheExtraInterpolationTick() {
        var tracking = new RiderTracking();
        tracking.sample(.975 * .975, 9.84375f);
        assertEquals(.5f, tracking.weight(true, 2, .975 * .975, 9.84375f));
        tracking.sample(.975 * .975, 9.84375f);
        assertEquals(1f, tracking.weight(true, 2, .975 * .975, 9.84375f));
        tracking.sample(.6 * .6, 2);
        assertEquals(.5f, tracking.weight(false, 2, .6 * .6, 2));
        assertEquals(1f, tracking.weight(false, 1, .6 * .6, 2));
        assertEquals(0f, tracking.weight(true, 0, 0, 0));
    }

    @Test void aNearAlignedStartAfterAStationaryPacketDoesNotDelayNormalLaunch() {
        var tracking = new RiderTracking();
        tracking.sample(0, 0);
        assertEquals(.5f, tracking.weight(true, 2, 0, 0));
        assertEquals(0f, tracking.weight(true, 0, 0, 0));
        tracking.sample(.02125 * .02125, 0);
        assertEquals(.5f, tracking.weight(true, 2, .02125 * .02125, 0));
        tracking.sample(.053125 * .053125, 0);
        assertEquals(1f, tracking.weight(true, 2, .06375 * .06375, 0));
    }

    @Test void omissionsAndBurstsKeepTheLegacyFollowUpEvenForOrdinarySamples() {
        for (boolean burst : new boolean[]{false, true}) {
            var tracking = new RiderTracking();
            tracking.sample(0, 0);
            assertEquals(.5f, tracking.weight(true, 2, 0, 0));
            if (burst) {
                tracking.sample(.25 * .25, 0);
                tracking.sample(.25 * .25, 0);
            } else {
                assertEquals(0f, tracking.weight(true, 0, 0, 0));
                assertEquals(0f, tracking.weight(true, 0, 0, 0));
            }
            tracking.sample(burst ? .25 * .25 : .75 * .75, 0);
            double position = .75 * tracking.weight(true, 2, .75 * .75, 0);
            assertEquals(.375, position);
            double target = 1;
            for (double expected : new double[]{.10625, .095625}) {
                tracking.sample(.25 * .25, 0);
                double error = target - position;
                double movement = error * tracking.weight(true, 2, error * error, 0);
                assertEquals(expected, movement * .34, 1e-10);
                position += movement;
                target += .25;
            }
        }
    }

    @Test void largeTranslationAndTurnKeepTheLegacyFollowUpWhileMoving() {
        var tracking = new RiderTracking();
        tracking.sample(0, 0);
        tracking.weight(true, 2, 0, 0);
        tracking.sample(1.125 * 1.125, 11.25f);
        assertEquals(.5f, tracking.weight(true, 2, 1.125 * 1.125, 11.25f));

        double position = .5625;
        float yaw = 5.625f;
        double target = 1.375;
        float targetYaw = 14.0625f;
        for (int tick = 0; tick < 40; tick++) {
            tracking.sample(.25 * .25, 2.8125f);
            double error = target - position;
            float turn = targetYaw - yaw;
            float weight = tracking.weight(true, 2, error * error, turn);
            assertEquals(.5f, weight);
            if (tick == 0) {
                assertEquals(.138125, error * weight * .34, 1e-10);
                assertEquals(1.434375, turn * weight * .34, 1e-6);
            }
            position += error * weight;
            yaw += turn * weight;
            target += .25;
            targetYaw += 2.8125f;
        }
    }

    @Test void oneLatePacketAtCruiseDoesNotCauseALateCorrectionHump() {
        var legacy = new TrackingReplay(false);
        var local = new TrackingReplay(true);
        for (var replay : new TrackingReplay[]{legacy, local}) {
            for (int tick = 0; tick < 10; tick++) replay.update(new Vec3(0, 0, tick * .5625));
            if (replay.local) assertEquals(replay.target, replay.position);
            replay.tick(); // One update arrives a client tick late with its successor.
            replay.receive(new Vec3(0, 0, 10 * .5625));
        }
        for (int tick = 11; tick < 51; tick++) {
            var sample = new Vec3(0, 0, tick * .5625);
            legacy.update(sample);
            local.update(sample);
            assertEquals(legacy.previous, local.previous);
            assertEquals(legacy.position, local.position);
        }
        for (int idle = 0; idle < 3; idle++) {
            legacy.tick();
            local.tick();
            assertEquals(legacy.position, local.position);
        }
    }

    @Test void aSettledStationarySampleOrNewSeatRearmsFastTracking() {
        var replay = new TrackingReplay(true);
        replay.update(Vec3.ZERO);
        replay.receive(new Vec3(.25, 0, 0));
        replay.update(new Vec3(.5, 0, 0));
        replay.tick(); // Both halves finished, but silence alone does not rearm.
        replay.tick();
        replay.update(new Vec3(.52125, 0, 0));
        replay.update(new Vec3(.574375, 0, 0));
        assertTrue(replay.position.x < replay.target.x);

        replay.tick();
        var stop = replay.target;
        replay.update(stop);
        replay.update(stop.add(.02125, 0, 0));
        replay.update(stop.add(.074375, 0, 0));
        assertEquals(replay.target, replay.position);

        replay.receive(stop.add(.25, 0, 0));
        replay.update(stop.add(.5, 0, 0));
        replay.tracking.startSeat();
        replay.update(stop.add(.75, 0, 0));
        replay.update(stop.add(1, 0, 0));
        assertEquals(replay.target, replay.position);
    }

    @Test void fullHeightCurbDoesNotCompressTheFollowUpAndRebaseClearsCadence() {
        var legacy = new TrackingReplay(false);
        var local = new TrackingReplay(true);
        for (var replay : new TrackingReplay[]{legacy, local}) {
            for (int tick = 0; tick < 10; tick++) replay.update(new Vec3(0, 0, tick * .5625));
            replay.update(new Vec3(0, 1, 10 * .5625));
            replay.update(new Vec3(0, 1, 11 * .5625));
        }
        assertEquals(.209203, legacy.frameStep(), 1e-6);
        assertTrue(local.frameStep() <= legacy.frameStep());

        var rebase = new Vec3(7, 4, -10);
        for (var replay : new TrackingReplay[]{legacy, local}) {
            replay.position = replay.target = rebase;
            replay.tracking.rebase();
            replay.update(rebase.add(0, 0, -.25));
            replay.update(rebase.add(0, 0, -.5));
        }
        assertEquals(legacy.position, local.position);
        assertEquals(legacy.frameStep(), local.frameStep());
    }

    private static final class TrackingReplay {
        final RiderTracking tracking = new RiderTracking();
        final boolean local;
        Vec3 position = Vec3.ZERO;
        Vec3 previous = position;
        Vec3 target = position;
        int steps;

        TrackingReplay(boolean local) {
            this.local = local;
        }

        void update(Vec3 next) {
            receive(next);
            tick();
        }

        void receive(Vec3 next) {
            tracking.sample(target.distanceToSqr(next), 0);
            target = next;
            steps = 2;
        }

        void tick() {
            previous = position;
            float weight = tracking.weight(local, steps, position.distanceToSqr(target), 0);
            if (weight == 0) return;
            steps = weight == 1 ? 0 : steps - 1;
            position = position.lerp(target, weight);
        }

        double frameStep() {
            return previous.distanceTo(previous.lerp(position, .34f));
        }
    }
}
