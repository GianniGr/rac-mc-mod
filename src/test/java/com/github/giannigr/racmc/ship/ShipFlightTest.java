package com.github.giannigr.racmc.ship;

import static com.github.giannigr.racmc.ship.ShipFlight.*;
import static org.junit.jupiter.api.Assertions.*;

import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class ShipFlightTest {
    @Test
    void inputCodecCarriesSignedTurnIntentAndNoTransform() {
        var packet = new ShipInputPayload(42, 8, 16, 3, ACTIVE | FORWARD | BOOST_HELD, -MAX_MOUSE_YAW);
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            ShipInputPayload.CODEC.encode(buffer, packet);
            assertEquals(20, buffer.readableBytes());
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
    void boostChangesOnlyForwardTargetAndReleaseEasesToCruise() {
        Vec3 velocity = Vec3.ZERO;
        for (int i = 0; i < 100; i++) velocity = step(UP, 0, 0, velocity, false, true, true).velocity();
        assertEquals(NORMAL_SPEED, velocity.horizontalDistance(), 1e-8);
        assertEquals(MAX_CLIMB, velocity.y, 1e-8);
        for (int i = 0; i < 100; i++) {
            velocity = step(UP | BOOST_HELD, 0, 0, velocity, false, true, true).velocity();
        }
        assertEquals(BOOST_SPEED, velocity.horizontalDistance(), 1e-8);
        assertEquals(MAX_CLIMB, velocity.y, 1e-8);
        var released = step(UP, 0, 0, velocity, false, true, true);
        assertFalse(released.boost());
        assertTrue(released.velocity().horizontalDistance() > NORMAL_SPEED);
        assertTrue(released.velocity().horizontalDistance() < BOOST_SPEED);
        var braked = step(FORWARD | BRAKE | BOOST_HELD, 0, 0, velocity, false, true, false);
        assertFalse(braked.deliveredForward(braked.velocity()));
        assertEquals(.525, braked.velocity().horizontalDistance(), 1e-8);
        assertEquals(Vec3.ZERO, step(FORWARD | BOOST_HELD, 0, 0, velocity, true, false, false)
                .velocity().multiply(1, 0, 1));

        var boost = step(BOOST_HELD, 0, 0, Vec3.ZERO, false, true, true);
        assertTrue(boost.boost() && boost.deliveredForward(boost.velocity()));
        assertFalse(boost.deliveredForward(new Vec3(0, .1, 0)));
        assertFalse(boost.deliveredForward(new Vec3(0, 0, -1)));
        assertFalse(step(BOOST_HELD, 0, 0, Vec3.ZERO, false, true, false).boost());
        assertEquals(Vec3.ZERO, step(UP | SNEAK, 0, 0, Vec3.ZERO, false, true, false).velocity());
        var down = Vec3.ZERO;
        for (int i = 0; i < 100; i++) down = step(SNEAK | BOOST_HELD, 0, 0, down, false, true, false).velocity();
        assertEquals(-MAX_DESCENT, down.y, 1e-8);
    }

    @Test
    void mouseWinsOverKeyboardAndNeverRepeatsOnStaleFrames() {
        assertEquals(-175, step(LEFT, 600, 179, Vec3.ZERO, false, true, true).yaw());
        assertEquals(-3.5, step(LEFT, 0, 0, Vec3.ZERO, false, true, true).turn());
        assertEquals(0, step(LEFT | RIGHT, 0, 0, Vec3.ZERO, false, true, true).turn());
        var input = new Input();
        assertFalse(input.accept(1, 0, 0, ACTIVE, 601, 1));
        assertFalse(input.accept(1, 0, 0, ACTIVE, -601, 1));
        assertFalse(input.accept(1, 0, 0, 0, 1, 1));
        assertTrue(input.accept(1, 0, 0, ACTIVE, -600, 1));
        assertEquals(-600, input.consumeMouseYaw(1));
        assertEquals(0, input.consumeMouseYaw(2));
        assertTrue(input.accept(2, 0, 0, ACTIVE, 600, 2));
        assertEquals(0, input.consumeMouseYaw(7));
    }

    @Test
    void airborneAndDelayedPressCannotBecomeGroundedExit() {
        var input = new Input();
        assertTrue(input.accept(1, 0, 0, ACTIVE, 0, 1));
        assertTrue(input.accept(2, 0, 0, ACTIVE | SNEAK, 0, 2));
        assertFalse(input.consumeExit(2, 0));
        assertTrue(input.accept(3, 0, 9, ACTIVE | SNEAK | EXIT_PRESS, 0, 3));
        assertTrue(input.accept(4, 9, 9, ACTIVE | SNEAK, 0, 4));
        assertFalse(input.consumeExit(4, 9));
        assertTrue(input.accept(5, 9, 9, ACTIVE, 0, 5));
        assertTrue(input.accept(6, 9, 9, ACTIVE | SNEAK | EXIT_PRESS, 0, 6));
        assertTrue(input.consumeExit(6, 9));
        assertFalse(input.consumeExit(6, 9));
        assertTrue(input.accept(7, 9, 9, ACTIVE | SNEAK | EXIT_PRESS, 0, 7));
        assertFalse(input.consumeExit(7, 9));
    }

    @Test
    void missedReorderedAndStaleFramesFailClosedForExitAndCruise() {
        var input = new Input();
        assertFalse(input.accept(1, 4, 4, 2048, 0, 1));
        assertFalse(input.accept(1, 4, 4, ACTIVE | EXIT_PRESS, 0, 1));
        assertTrue(input.accept(1, 4, 4, ACTIVE, 0, 1));
        assertTrue(input.consumeCruiseReset());
        assertTrue(input.accept(3, 4, 4, ACTIVE | SNEAK | EXIT_PRESS, 0, 3));
        assertFalse(input.consumeExit(3, 4));
        assertFalse(input.accept(2, 4, 4, ACTIVE, 0, 4));
        assertTrue(input.accept(4, 4, 4, ACTIVE | BOOST_HELD, 0, 4));
        assertFalse(input.accept(5, 4, 4, ACTIVE, 0, 4));
        assertEquals(ACTIVE | BOOST_HELD, input.fresh(8));
        assertEquals(0, input.fresh(9));
        assertTrue(input.accept(5, 4, 4, ACTIVE | SNEAK | EXIT_PRESS, 0, 9));
        assertTrue(input.consumeCruiseReset());
        assertFalse(input.consumeExit(9, 4));
        assertTrue(input.accept(6, 0, 4, 0, 0, 10));
        assertTrue(input.accept(7, 4, 4, ACTIVE | SNEAK, 0, 11));
        assertTrue(input.consumeCruiseReset());
        assertFalse(input.consumeExit(11, 4));
        input.clearIntent();
        assertEquals(0, input.fresh(11));
        assertFalse(input.accept(7, 0, 0, ACTIVE | FORWARD, 0, 12));
    }

    @Test
    void newerNeutralMovementCannotRefreshAnOldPendingExitEdge() {
        var input = new Input();
        assertTrue(input.accept(1, 4, 4, ACTIVE, 0, 1));
        assertTrue(input.accept(2, 4, 4, ACTIVE | SNEAK | EXIT_PRESS, 0, 2));
        assertTrue(input.accept(3, 4, 4, ACTIVE, 0, 12));
        assertFalse(input.consumeExit(12, 4));
    }
}
