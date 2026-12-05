package com.github.giannigr.racmc.presentation.client;

import static com.github.giannigr.racmc.presentation.client.Rac1BoltHudVisibility.GameplayDisplay.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
    private void tab(int action, long now) { visibility.tab(action, true, now); }

    @Test void quickTapPersistsFromPressEvenIfReleasePrecedesFirstRender() {
        visibility.update(level, player, false, true, 0);
        tab(GLFW_PRESS, 0);
        tab(GLFW_RELEASE, SECOND / 20);
        assertTrue(visibility.visible(SECOND));
        assertTrue(visibility.visible(2 * SECOND - 1));
        assertFalse(visibility.visible(2 * SECOND));
    }

    @Test void holdOutlastsTwoSecondsWithoutRepeatsExtendingOrToggling() {
        visibility.update(level, player, false, true, 0);
        tab(GLFW_PRESS, 0);
        tab(GLFW_REPEAT, SECOND);
        tab(GLFW_RELEASE, SECOND + 1);
        assertFalse(visibility.visible(2 * SECOND));

        tab(GLFW_PRESS, 3 * SECOND);
        tab(GLFW_REPEAT, 5 * SECOND);
        assertTrue(visibility.visible(6 * SECOND));
        tab(GLFW_RELEASE, 6 * SECOND);
        assertFalse(visibility.visible(6 * SECOND));
    }

    @Test void blurBetweenObservationsClearsTapAndHoldAndRefocusIgnoresRepeat() {
        visibility.update(level, player, false, true, 0);
        tab(GLFW_PRESS, 0);
        visibility.focusLost(); // Native focus loss before another tick or render.
        visibility.update(level, player, false, true, SECOND);
        tab(GLFW_REPEAT, SECOND);
        assertFalse(visibility.visible(SECOND));
        tab(GLFW_RELEASE, SECOND + 1);
        tab(GLFW_PRESS, SECOND + 2);
        tab(GLFW_RELEASE, SECOND + 3);
        assertTrue(visibility.visible(2 * SECOND));
    }

    @Test void syntheticReleaseCannotArmAReclassifiedPressAfterRefocus() {
        visibility.update(level, player, false, true, 0);
        tab(GLFW_PRESS, 0);
        visibility.focusLost();
        visibility.update(level, player, false, false, SECOND / 2);
        visibility.tab(GLFW_RELEASE, false, SECOND / 2);
        assertFalse(visibility.visible(SECOND / 2));
        visibility.update(level, player, false, true, SECOND);
        tab(GLFW_PRESS, SECOND);
        tab(GLFW_REPEAT, SECOND + 1);
        assertFalse(visibility.visible(SECOND + 1));
        tab(GLFW_RELEASE, SECOND + 2);
        tab(GLFW_PRESS, SECOND + 3);
        assertTrue(visibility.visible(SECOND + 3));
    }

    @Test void refocusWithNoHeldEvidenceAllowsTheFirstPress() {
        visibility.update(level, player, false, true, 0);
        tab(GLFW_PRESS, 0);
        tab(GLFW_RELEASE, 1);
        visibility.focusLost();
        visibility.update(level, player, false, true, SECOND);
        assertFalse(visibility.visible(SECOND));
        tab(GLFW_PRESS, SECOND);
        assertTrue(visibility.visible(SECOND));
    }

    @Test void tabPressedInsideCommerceStillQualifiesAsHeldAtBlur() {
        visibility.update(level, player, true, true, 0);
        tab(GLFW_PRESS, 0);
        visibility.focusLost();
        visibility.tab(GLFW_RELEASE, false, 1);
        visibility.update(level, player, false, false, SECOND);
        visibility.update(level, player, false, true, 2 * SECOND);
        tab(GLFW_PRESS, 2 * SECOND);
        assertFalse(visibility.visible(2 * SECOND));
    }

    @Test void lastCommerceExitStartsExactlyFourSecondsWithoutExtendingPickup() {
        long pickup = 1;
        visibility.update(level, player, true, true, 0);
        tab(GLFW_PRESS, SECOND);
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
        visibility.focusLost();
        assertFalse(visibility.visible(2 * SECOND));
    }

    @Test void hidingIsLiveForTabAndCommerceCarryButKeepsTheOpenCommerceWallet() {
        visibility.update(level, player, false, true, 0);
        assertEquals(PICKUP, visibility.gameplayDisplay(0, true));
        assertEquals(HIDDEN, visibility.gameplayDisplay(0, false));
        assertEquals(PICKUP, visibility.gameplayDisplay(0, true));

        tab(GLFW_PRESS, 0);
        assertEquals(PINNED, visibility.gameplayDisplay(SECOND, true));
        assertEquals(HIDDEN, visibility.gameplayDisplay(SECOND, false));
        assertFalse(visibility.screenBalanceVisible(SECOND, false));
        assertEquals(PINNED, visibility.gameplayDisplay(SECOND + 1, true));

        visibility.update(level, player, true, true, 2 * SECOND);
        assertTrue(visibility.screenBalanceVisible(2 * SECOND, false));
        assertEquals(HIDDEN, visibility.gameplayDisplay(2 * SECOND, false));
        visibility.update(level, player, false, true, 3 * SECOND);
        assertFalse(visibility.screenBalanceVisible(4 * SECOND, false));
        assertTrue(visibility.screenBalanceVisible(4 * SECOND, true));
        assertFalse(visibility.screenBalanceVisible(7 * SECOND, true));
    }

    @Test void changingLevelOrPlayerDropsTransientStateAndCannotLeakToTitle() {
        visibility.update(level, player, false, true, 0);
        tab(GLFW_PRESS, 0);
        Object otherLevel = new Object();
        visibility.update(otherLevel, player, false, true, SECOND);
        assertFalse(visibility.visible(SECOND));
        visibility.update(otherLevel, player, true, true, SECOND);
        visibility.update(otherLevel, player, false, true, 2 * SECOND);
        visibility.update(otherLevel, new Object(), false, true, 3 * SECOND);
        assertFalse(visibility.visible(3 * SECOND));
        visibility.update(null, null, false, true, 4 * SECOND);
        tab(GLFW_RELEASE, 4 * SECOND);
        tab(GLFW_PRESS, 4 * SECOND);
        assertFalse(visibility.visible(4 * SECOND));
    }
}
