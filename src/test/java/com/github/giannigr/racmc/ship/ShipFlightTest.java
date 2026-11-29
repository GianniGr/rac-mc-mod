package com.github.giannigr.racmc.ship;

import static com.github.giannigr.racmc.ship.ShipFlight.*;
import static com.github.giannigr.racmc.ship.ShipFlight.MouseTurn.NONE;
import static org.junit.jupiter.api.Assertions.*;

import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class ShipFlightTest {
    @Test
    void inputCodecCarriesSignedTurnIntentAndNoTransform() {
        var packet = new ShipInputPayload(42, 8, 16, 3, ACTIVE | FORWARD | BOOST_HELD | BOOST_PRESS,
                -MAX_MOUSE_TURN, 523, 31);
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            ShipInputPayload.CODEC.encode(buffer, packet);
            assertEquals(26, buffer.readableBytes());
            assertEquals(packet, ShipInputPayload.CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
            assertThrows(IndexOutOfBoundsException.class, () -> ShipInputPayload.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void cruiseRequiresReleaseAndNewWAfterBrakeApproachGuardAndFocus() {
        var cruise = new Cruise();
        int w = ACTIVE | FORWARD;
        assertFalse(cruise.update(w | UP, false));
        assertFalse(cruise.update(w, true));
        assertFalse(cruise.update(ACTIVE, true));
        assertTrue(cruise.update(w, true));
        assertTrue(cruise.update(ACTIVE, true));
        assertFalse(cruise.update(w | BRAKE, true));
        assertFalse(cruise.update(w, true));
        assertFalse(cruise.update(ACTIVE | BRAKE, true));
        assertTrue(cruise.update(w, true));
        assertFalse(cruise.update(w | SNEAK, true));
        assertFalse(cruise.update(w, true));
        cruise.update(ACTIVE, true);
        assertTrue(cruise.update(w, true));
        cruise.stop(); // native sweep or pedestrian guard
        assertFalse(cruise.update(w, true));
        cruise.update(ACTIVE, true);
        assertTrue(cruise.update(w, true));
        assertFalse(cruise.update(w | RESET_CRUISE, true));
        assertFalse(cruise.update(w, true));
        cruise.update(ACTIVE | RESET_CRUISE, true);
        assertTrue(cruise.update(w, true));
        assertFalse(cruise.update(0, true));
        assertFalse(cruise.update(w, true));
    }

    @Test
    void boostTogglePersistsAcrossReleaseAndEveryCruiseStopClearsIt() {
        int press = ACTIVE | BOOST_HELD | BOOST_PRESS;
        var cruise = new Cruise();
        cruise.update(ACTIVE, false);
        assertFalse(cruise.update(press, false));
        assertFalse(cruise.boosted());
        assertFalse(cruise.update(press, true)); // no W: never arms a future flight
        cruise.update(ACTIVE, true);
        assertTrue(cruise.update(ACTIVE | FORWARD | BOOST_HELD, true));
        assertFalse(cruise.boosted());
        assertTrue(cruise.update(press, true));
        assertTrue(cruise.boosted());
        cruise.update(ACTIVE, true);
        assertTrue(cruise.boosted());
        cruise.update(press, true);
        assertFalse(cruise.boosted());

        for (int interrupt : new int[]{0, ACTIVE | BRAKE, ACTIVE | SNEAK, ACTIVE | RESET_CRUISE}) {
            cruise.update(ACTIVE, true);
            cruise.update(press | FORWARD, true);
            assertTrue(cruise.boosted());
            assertFalse(cruise.update(interrupt | (interrupt == 0 ? 0 : BOOST_HELD), true));
            assertFalse(cruise.boosted());
        }
        cruise.update(ACTIVE, true);
        cruise.update(press | FORWARD, true);
        assertTrue(cruise.boosted());
        cruise.stop(); // blocked sweep, touchdown or seat transition
        assertFalse(cruise.boosted());
        assertFalse(cruise.update(ACTIVE | FORWARD | BOOST_HELD, true));
        cruise.update(ACTIVE | BOOST_HELD, true);
        assertTrue(cruise.update(ACTIVE | FORWARD | BOOST_HELD, true));
        assertFalse(cruise.boosted());
    }

    @Test
    void serverConsumesBoostEdgeOnceAndRejectsRepeatsGapsAndInterruptedEpochs() {
        var input = new Input();
        int press = ACTIVE | BOOST_HELD | BOOST_PRESS;
        assertFalse(input.accept(1, 0, 0, ACTIVE | BOOST_PRESS, NONE, 1, 1));
        assertFalse(input.accept(1, 0, 0, ACTIVE | BOOST_SELECTED, NONE, 1, 1));
        assertTrue(input.accept(1, 0, 0, ACTIVE, NONE, 1, 1));
        assertTrue(input.consumeCruiseReset());
        assertTrue(input.accept(2, 0, 0, press, NONE, 1, 2));
        assertEquals(press, input.consumeFlightFlags(2));
        assertEquals(ACTIVE | BOOST_HELD, input.consumeFlightFlags(3));
        assertFalse(input.accept(2, 0, 0, press, NONE, 1, 3));
        assertTrue(input.accept(3, 0, 0, press, NONE, 1, 3));
        assertEquals(0, input.consumeFlightFlags(3) & BOOST_PRESS);
        assertTrue(input.accept(4, 0, 0, ACTIVE, NONE, 1, 4));
        assertTrue(input.accept(6, 0, 0, press, NONE, 1, 5));
        assertEquals(0, input.consumeFlightFlags(5) & BOOST_PRESS);
        assertTrue(input.accept(7, 0, 0, ACTIVE, NONE, 1, 6));
        assertTrue(input.accept(8, 0, 0, press, NONE, 2, 7)); // neutral focus frame was lost
        assertTrue(input.consumeCruiseReset());
        assertEquals(0, input.consumeFlightFlags(7) & BOOST_PRESS);
        assertTrue(input.accept(9, 0, 0, ACTIVE, NONE, 2, 8));
        assertTrue(input.accept(10, 0, 0, press, NONE, 2, 13));
        assertTrue(input.consumeCruiseReset());
        assertEquals(0, input.consumeFlightFlags(13) & BOOST_PRESS);
        assertTrue(input.accept(11, 0, 0, ACTIVE, NONE, 2, 14));
        assertTrue(input.accept(12, 0, 0, press | SNEAK, NONE, 2, 15));
        assertEquals(0, input.consumeFlightFlags(15) & BOOST_PRESS);
    }

    @Test
    void disablingBoostEasesForwardSpeedWithoutChangingManualLift() {
        Vec3 velocity = Vec3.ZERO;
        for (int i = 0; i < 100; i++) velocity = step(UP, NONE, 0, 0, velocity, false, true, true).velocity();
        assertEquals(NORMAL_SPEED, velocity.horizontalDistance(), 1e-8);
        assertEquals(MAX_CLIMB, velocity.y, 1e-8);
        for (int i = 0; i < 100; i++) {
            velocity = step(UP | BOOST_SELECTED, NONE, 0, 0, velocity, false, true, true).velocity();
        }
        assertEquals(BOOST_SPEED, velocity.horizontalDistance(), 1e-8);
        assertEquals(MAX_CLIMB, velocity.y, 1e-8);
        var released = step(UP, NONE, 0, 0, velocity, false, true, true);
        assertFalse(released.boost());
        assertTrue(released.velocity().horizontalDistance() > NORMAL_SPEED);
        assertTrue(released.velocity().horizontalDistance() < BOOST_SPEED);
        var braked = step(FORWARD | BRAKE | BOOST_SELECTED, NONE, 0, 0, velocity, false, true, false);
        assertFalse(braked.deliveredForward(braked.velocity()));
        assertEquals(.525, braked.velocity().horizontalDistance(), 1e-8);
        assertEquals(Vec3.ZERO, step(FORWARD | BOOST_HELD, NONE, 0, 0, velocity, true, false, false)
                .velocity().multiply(1, 0, 1));

        var boost = step(BOOST_SELECTED, NONE, 0, 0, Vec3.ZERO, false, true, true);
        assertTrue(boost.boost() && boost.deliveredForward(boost.velocity()));
        assertFalse(boost.deliveredForward(new Vec3(0, .1, 0)));
        assertFalse(boost.deliveredForward(new Vec3(0, 0, -1)));
        assertFalse(step(BOOST_HELD, NONE, 0, 0, Vec3.ZERO, false, true, true).boost());
        assertFalse(step(BOOST_SELECTED, NONE, 0, 0, Vec3.ZERO, false, true, false).boost());
        assertEquals(Vec3.ZERO, step(UP | SNEAK, NONE, 0, 0, Vec3.ZERO, false, true, false).velocity());
        var down = Vec3.ZERO;
        for (int i = 0; i < 100; i++) down = step(SNEAK | BOOST_SELECTED, NONE, 0, 0, down, false, true, false).velocity();
        assertEquals(-MAX_DESCENT, down.y, 1e-8);
    }

    @Test
    void mouseWinsOverKeyboardAndNeverRepeatsOnStaleFrames() {
        assertEquals(-175, step(LEFT, new MouseTurn(600, 0), 179, 0, Vec3.ZERO, false, true, true).yaw());
        assertEquals(-3.5, step(LEFT, NONE, 0, 0, Vec3.ZERO, false, true, true).turn());
        assertEquals(0, step(LEFT | RIGHT, NONE, 0, 0, Vec3.ZERO, false, true, true).turn());
        var input = new Input();
        assertFalse(input.accept(1, 0, 0, ACTIVE, new MouseTurn(601, 0), 0, 1));
        assertFalse(input.accept(1, 0, 0, ACTIVE, new MouseTurn(0, -601), 0, 1));
        assertFalse(input.accept(1, 0, 0, 0, new MouseTurn(0, 1), 0, 1));
        var mouse = new MouseTurn(-600, 600);
        assertTrue(input.accept(1, 0, 0, ACTIVE, mouse, 0, 1));
        assertEquals(mouse, input.consumeMouse(1));
        assertEquals(NONE, input.consumeMouse(2));
        assertTrue(input.accept(2, 0, 0, ACTIVE, mouse, 0, 2));
        assertEquals(NONE, input.consumeMouse(7));
    }

    @Test
    void groundedSteeringDoesNotRotateOrCarryIntoLiftoff() {
        int lift = ACTIVE | UP | RIGHT;
        var mouse = new MouseTurn(500, -600);
        var input = new Input();
        assertTrue(input.accept(1, 0, 0, lift, mouse, 0, 1));
        var grounded = step(input.fresh(1), input.consumeMouse(1), 225, 4, Vec3.ZERO, true, false, false);
        assertEquals(225, grounded.yaw());
        assertEquals(0, grounded.turn());
        assertEquals(0, grounded.pitch());
        assertEquals(0, grounded.velocity().horizontalDistance());
        assertTrue(grounded.velocity().y > 0);
        assertEquals(0, step(lift, NONE, 0, 0, Vec3.ZERO, true, false, false).yaw());
        input.clearSteering();
        assertEquals(ACTIVE | UP, input.fresh(2));
        assertEquals(NONE, input.consumeMouse(2));
        assertTrue(input.accept(2, 0, 0, ACTIVE | LEFT, mouse, 0, 2));
        var airborne = step(input.fresh(2), input.consumeMouse(2), 0, 0, Vec3.ZERO, false, true, false);
        assertEquals(5, airborne.yaw());
        assertEquals(-6, airborne.pitch());
        assertEquals(Vec3.ZERO, airborne.velocity());
    }

    @Test
    void pitchProjectsForwardThrustWithinVerticalCapsAndLeavesManualAxesInCharge() {
        var climb = new MouseTurn(0, -600);
        var dive = new MouseTurn(0, 600);
        assertEquals(Vec3.ZERO, step(ACTIVE, climb, 0, 0, Vec3.ZERO, true, false, false).velocity());
        assertEquals(Vec3.ZERO, step(ACTIVE, dive, 0, 0, Vec3.ZERO, false, true, false).velocity());
        var rising = step(ACTIVE, climb, 90, -5, Vec3.ZERO, false, true, true);
        assertEquals(-MAX_PITCH, rising.pitch());
        assertEquals(0, rising.velocity().z, 1e-7);
        assertEquals(-.27 * NORMAL_SPEED * Math.cos(Math.toRadians(MAX_TRAVEL_PITCH)), rising.velocity().x, 1e-7);
        assertEquals(.42 * MAX_CLIMB, rising.velocity().y, 1e-7);
        assertEquals(-.42 * MAX_DESCENT, step(ACTIVE, dive, 0, 5, Vec3.ZERO, false, true, true).velocity().y, 1e-7);
        var halfPitch = step(ACTIVE, NONE, 0, -MAX_PITCH / 2, Vec3.ZERO, false, true, true);
        assertEquals(.42 * NORMAL_SPEED * Math.sin(Math.toRadians(MAX_TRAVEL_PITCH / 2)), halfPitch.velocity().y, 1e-7);
        var poweredDive = step(ACTIVE | BOOST_SELECTED, dive, 0, 5, Vec3.ZERO, false, true, true);
        assertEquals(MAX_PITCH, poweredDive.pitch());
        assertEquals(-.42 * MAX_DESCENT, poweredDive.velocity().y, 1e-7);
        assertEquals(.42 * MAX_CLIMB, step(ACTIVE | BOOST_SELECTED, climb, 0, -5, Vec3.ZERO, false, true, true)
                .velocity().y, 1e-7);
        assertEquals(.42 * MAX_CLIMB, step(ACTIVE | UP, dive, 0, 0, Vec3.ZERO, false, true, true)
                .velocity().y, 1e-7);
        assertEquals(-.42 * MAX_DESCENT, step(ACTIVE | SNEAK, climb, 0, 0, Vec3.ZERO, false, true, false)
                .velocity().y, 1e-7);
        assertEquals(Vec3.ZERO, step(ACTIVE | UP | SNEAK, climb, 0, 0, Vec3.ZERO, false, true, true).velocity());
        assertEquals(Vec3.ZERO, step(ACTIVE | BRAKE, climb, 0, 0, Vec3.ZERO, false, true, false).velocity());
        assertEquals(0, step(0, NONE, 0, MAX_PITCH, Vec3.ZERO, false, true, false).pitch());
        assertEquals(0, step(ACTIVE | RESET_CRUISE, dive, 0, MAX_PITCH, Vec3.ZERO, false, true, false).pitch());
        assertEquals(0, step(ACTIVE, NONE, 0, MAX_PITCH, Vec3.ZERO, false, false, false).pitch());

        var climbingCruise = Vec3.ZERO;
        var descendingCruise = Vec3.ZERO;
        for (int tick = 0; tick < 40; tick++) {
            climbingCruise = step(ACTIVE, NONE, 0, -MAX_PITCH, climbingCruise, false, true, true).velocity();
            descendingCruise = step(ACTIVE, NONE, 0, MAX_PITCH, descendingCruise, false, true, true).velocity();
        }
        assertEquals(3.6, climbingCruise.y * 20, .001);
        assertEquals(-2.8, descendingCruise.y * 20, .001);
        assertEquals(7.128, climbingCruise.horizontalDistance() * 20, .001);
    }

    @Test
    void airborneAndDelayedPressCannotBecomeGroundedExit() {
        var input = new Input();
        assertTrue(input.accept(1, 0, 0, ACTIVE, NONE, 0, 1));
        assertTrue(input.accept(2, 0, 0, ACTIVE | SNEAK, NONE, 0, 2));
        assertFalse(input.consumeExit(2, 0));
        assertTrue(input.accept(3, 0, 9, ACTIVE | SNEAK | EXIT_PRESS, NONE, 0, 3));
        assertTrue(input.accept(4, 9, 9, ACTIVE | SNEAK, NONE, 0, 4));
        assertFalse(input.consumeExit(4, 9));
        assertTrue(input.accept(5, 9, 9, ACTIVE, NONE, 0, 5));
        assertTrue(input.accept(6, 9, 9, ACTIVE | SNEAK | EXIT_PRESS, NONE, 0, 6));
        assertTrue(input.consumeExit(6, 9));
        assertFalse(input.consumeExit(6, 9));
        assertTrue(input.accept(7, 9, 9, ACTIVE | SNEAK | EXIT_PRESS, NONE, 0, 7));
        assertFalse(input.consumeExit(7, 9));
    }

    @Test
    void missedReorderedAndStaleFramesFailClosedForExitAndCruise() {
        var input = new Input();
        assertFalse(input.accept(1, 4, 4, BOOST_SELECTED, NONE, 0, 1));
        assertFalse(input.accept(1, 4, 4, ACTIVE | EXIT_PRESS, NONE, 0, 1));
        assertTrue(input.accept(1, 4, 4, ACTIVE, NONE, 0, 1));
        assertTrue(input.consumeCruiseReset());
        assertTrue(input.accept(3, 4, 4, ACTIVE | SNEAK | EXIT_PRESS, NONE, 0, 3));
        assertFalse(input.consumeExit(3, 4));
        assertFalse(input.accept(2, 4, 4, ACTIVE, NONE, 0, 4));
        assertTrue(input.accept(4, 4, 4, ACTIVE | BOOST_HELD, NONE, 0, 4));
        assertFalse(input.accept(5, 4, 4, ACTIVE, NONE, 0, 4));
        assertEquals(ACTIVE | BOOST_HELD, input.fresh(8));
        assertEquals(0, input.fresh(9));
        assertTrue(input.accept(5, 4, 4, ACTIVE | SNEAK | EXIT_PRESS, NONE, 0, 9));
        assertTrue(input.consumeCruiseReset());
        assertFalse(input.consumeExit(9, 4));
        assertTrue(input.accept(6, 0, 4, 0, NONE, 0, 10));
        assertTrue(input.accept(7, 4, 4, ACTIVE | SNEAK, NONE, 0, 11));
        assertTrue(input.consumeCruiseReset());
        assertFalse(input.consumeExit(11, 4));
        input.clearIntent();
        assertEquals(0, input.fresh(11));
        assertFalse(input.accept(7, 0, 0, ACTIVE | FORWARD, NONE, 0, 12));
    }

    @Test
    void newerNeutralMovementCannotRefreshAnOldPendingExitEdge() {
        var input = new Input();
        assertTrue(input.accept(1, 4, 4, ACTIVE, NONE, 0, 1));
        assertTrue(input.accept(2, 4, 4, ACTIVE | SNEAK | EXIT_PRESS, NONE, 0, 2));
        assertTrue(input.accept(3, 4, 4, ACTIVE, NONE, 0, 12));
        assertFalse(input.consumeExit(12, 4));
    }
}
