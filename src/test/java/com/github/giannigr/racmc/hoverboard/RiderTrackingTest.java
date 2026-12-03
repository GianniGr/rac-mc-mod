package com.github.giannigr.racmc.hoverboard;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RiderTrackingTest {
    @Test void onlyConsecutiveLocalSamplesRemoveTheExtraInterpolationTick() {
        var tracking = new RiderTracking();
        assertFalse(sample(tracking, true, .975, 9.84375f));
        assertTrue(sample(tracking, true, .975, 9.84375f));
        assertFalse(sample(tracking, false, .6, 2));
        assertFalse(sample(tracking, true, .6, 2));
        assertTrue(sample(tracking, true, .6, 2));

        tracking.reset(); // Release, epoch change or checked recovery.
        assertFalse(sample(tracking, true, .6, 2));
        assertTrue(sample(tracking, true, .6, 2));
    }

    @Test void gapsBurstsAndLargeCorrectionsKeepTheLegacyTwoStepTracking() {
        var tracking = new RiderTracking();
        sample(tracking, true, .6, 2);
        assertTrue(sample(tracking, true, .6, 2));
        assertFalse(tracking.advanceDirectly(true, 0, 0));
        assertFalse(sample(tracking, true, 3.2, 55));
        assertFalse(sample(tracking, true, 1.4, 3));
        assertFalse(sample(tracking, true, .8, 14));
        assertTrue(sample(tracking, true, .8, 9));

        tracking.sample();
        assertFalse(sample(tracking, true, .6, 2));
        assertFalse(sample(tracking, true, .6, 2));
        assertTrue(sample(tracking, true, .6, 2));
    }

    private static boolean sample(RiderTracking tracking, boolean local, double distance, float yaw) {
        tracking.sample();
        return tracking.advanceDirectly(local, distance * distance, yaw);
    }
}
