package com.github.giannigr.racmc.client;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.lwjgl.glfw.GLFW.GLFW_PRESS;
import static org.lwjgl.glfw.GLFW.GLFW_RELEASE;
import static org.lwjgl.glfw.GLFW.GLFW_REPEAT;

import org.junit.jupiter.api.Test;

class Rac1BoltHudVisibilityTest {
    private static final long SECOND = 1_000_000_000L;
    private final Object level = new Object();
    private final Object player = new Object();
    private final Rac1BoltHudVisibility visibility = new Rac1BoltHudVisibility();

    @Test void quickTapPersistsFromPressEvenIfReleasePrecedesFirstRender() {
        visibility.update(level, player, false, true, 0);
        visibility.tab(GLFW_PRESS, 0);
        visibility.tab(GLFW_RELEASE, SECOND / 20);
        assertTrue(visibility.visible(SECOND));
        assertTrue(visibility.visible(2 * SECOND - 1));
        assertFalse(visibility.visible(2 * SECOND));
    }

    @Test void holdOutlastsTwoSecondsWithoutRepeatsExtendingOrToggling() {
        visibility.update(level, player, false, true, 0);
        visibility.tab(GLFW_PRESS, 0);
        visibility.tab(GLFW_REPEAT, SECOND);
        visibility.tab(GLFW_RELEASE, SECOND + 1);
        assertFalse(visibility.visible(2 * SECOND));

        visibility.tab(GLFW_PRESS, 3 * SECOND);
        visibility.tab(GLFW_REPEAT, 5 * SECOND);
        assertTrue(visibility.visible(6 * SECOND));
        visibility.tab(GLFW_RELEASE, 6 * SECOND);
        assertFalse(visibility.visible(6 * SECOND));
    }

    @Test void blurBetweenObservationsClearsTapAndHoldAndRefocusIgnoresRepeat() {
        visibility.update(level, player, false, true, 0);
        visibility.tab(GLFW_PRESS, 0);
        visibility.clearTransient(); // Native focus loss before another tick or render.
        visibility.update(level, player, false, true, SECOND);
        visibility.tab(GLFW_REPEAT, SECOND);
        assertFalse(visibility.visible(SECOND));
        visibility.tab(GLFW_RELEASE, SECOND + 1);
        visibility.tab(GLFW_PRESS, SECOND + 2);
        visibility.tab(GLFW_RELEASE, SECOND + 3);
        assertTrue(visibility.visible(2 * SECOND));
    }

    @Test void lastCommerceExitStartsExactlyFourSecondsWithoutExtendingPickup() {
        long pickup = 1;
        visibility.update(level, player, true, true, 0);
        visibility.tab(GLFW_PRESS, SECOND);
        // Another commerce screen does not end the pin.
        visibility.update(level, player, true, true, 4 * SECOND);
        assertTrue(visibility.visible(10 * SECOND));
        visibility.update(level, player, false, true, 10 * SECOND);
        assertTrue(visibility.visible(14 * SECOND - 1));
        assertFalse(visibility.visible(14 * SECOND));
        assertFalse(Rac1BoltHudTime.visible(pickup, 10 * SECOND));
    }

    @Test void latePickupRemainsEligibleAfterCarryExpires() {
        visibility.update(level, player, true, true, 0);
        visibility.update(level, player, false, true, SECOND);
        assertFalse(visibility.visible(5 * SECOND));
        assertTrue(Rac1BoltHudTime.visible(3 * SECOND, 5 * SECOND));
    }

    @Test void blurClearsCarryButDoesNotHideAnOpenCommerceScreen() {
        visibility.update(level, player, true, true, 0);
        visibility.update(level, player, true, false, SECOND);
        assertTrue(visibility.visible(SECOND));
        visibility.update(level, player, true, true, SECOND);
        visibility.update(level, player, false, true, SECOND);
        assertTrue(visibility.visible(SECOND));
        visibility.clearTransient();
        assertFalse(visibility.visible(2 * SECOND));
    }

    @Test void changingLevelOrPlayerDropsTransientStateAndCannotLeakToTitle() {
        visibility.update(level, player, false, true, 0);
        visibility.tab(GLFW_PRESS, 0);
        Object otherLevel = new Object();
        visibility.update(otherLevel, player, false, true, SECOND);
        assertFalse(visibility.visible(SECOND));
        visibility.update(otherLevel, player, true, true, SECOND);
        visibility.update(otherLevel, player, false, true, 2 * SECOND);
        visibility.update(otherLevel, new Object(), false, true, 3 * SECOND);
        assertFalse(visibility.visible(3 * SECOND));
        visibility.update(null, null, false, true, 4 * SECOND);
        visibility.tab(GLFW_PRESS, 4 * SECOND);
        assertFalse(visibility.visible(4 * SECOND));
    }
}
