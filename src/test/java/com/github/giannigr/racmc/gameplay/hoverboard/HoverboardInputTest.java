package com.github.giannigr.racmc.gameplay.hoverboard;

import static com.github.giannigr.racmc.gameplay.hoverboard.HoverboardInput.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class HoverboardInputTest {
    @Test void neutralFrameAndTimeoutRequireFreshEdges() {
        var input = new HoverboardInput();
        assertTrue(input.accept(1, ACTIVE | JUMP, 1));
        assertFalse(input.sample(1).jumpPressed());
        assertTrue(input.accept(2, ACTIVE, 2));
        input.sample(2);
        assertTrue(input.accept(3, ACTIVE | JUMP | EXIT, 3));
        var held = input.sample(3);
        assertTrue(held.jumpHeld() && held.jumpPressed() && held.exitPressed());
        assertFalse(input.sample(4).jumpPressed());
        assertFalse(input.accept(2, ACTIVE, 5));
        assertFalse(input.accept(3, 0, 7));
        assertTrue(input.sample(8).active());
        assertFalse(input.sample(9).active());
        assertTrue(input.accept(4, ACTIVE | JUMP | EXIT, 10));
        assertFalse(input.sample(10).exitPressed());
        assertTrue(input.accept(5, 0, 11));
        assertTrue(input.accept(6, ACTIVE | JUMP, 11));
        assertFalse(input.sample(11).jumpPressed());
    }

    @Test void onlyExactControlsAndPositiveSequenceAreAdmitted() {
        var input = new HoverboardInput();
        assertFalse(input.accept(0, ACTIVE, 3));
        assertFalse(input.accept(-1, ACTIVE, 3));
        assertFalse(input.accept(1, BOOST, 3));
        assertFalse(input.accept(1, ACTIVE | 256, 3));
        assertTrue(input.accept(1, ACTIVE | LEFT | RIGHT | FORWARD | BRAKE, 3));
        var keys = input.sample(3);
        assertEquals(0, keys.steer());
        assertTrue(keys.forward() && keys.brake());
    }

    @Test void boundedMotionUsesSourceRatesAndStopsDrivingOnLossOfInput() {
        var motion = new HoverboardMotion();
        motion.reset(0, false);
        var forward = new Keys(true, false, false, 0, false, false, false, false);
        for (int tick = 0; tick < 30; tick++) {
            motion.beginTick(forward, true);
            advanceGround(motion, forward);
        }
        assertEquals(11.25, 60 * motion.displacement().horizontalDistance(), 0.0001);
        motion.grantPickup(Integer.MAX_VALUE);
        for (int tick = 0; tick < 20; tick++) {
            motion.beginTick(forward, true);
            advanceGround(motion, forward);
        }
        assertEquals(19.5, 60 * motion.displacement().horizontalDistance(), 0.0001);
        motion.scrub(0.5);
        assertEquals(9.75, 60 * motion.displacement().horizontalDistance(), 0.0001);
        var stale = new HoverboardInput().sample(0);
        motion.beginTick(stale, true);
        advanceGround(motion, stale);
        assertFalse(motion.boosting());
        assertEquals(0, motion.displacement().horizontalDistance());
    }

    private static void advanceGround(HoverboardMotion motion, Keys keys) {
        for (int step = 0; step < HoverboardMotion.STEPS; step++) {
            motion.advance(keys, true, true);
            motion.contacts(true, motion.displacement().y, 0, false);
        }
    }
}
