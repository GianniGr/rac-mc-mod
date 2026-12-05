package com.github.giannigr.racmc.presentation.client;

import org.lwjgl.glfw.GLFW;

/** Client-local reveals. Pickup animation and timestamps live separately. */
final class Rac1BoltHudVisibility {
    enum GameplayDisplay { HIDDEN, PICKUP, PINNED }

    private static final long TAB_NANOS = 2_000_000_000L;
    private Object level, player;
    private boolean commerce;
    private boolean tabDown, tabBlockedUntilRelease;
    private boolean tabHeld, tabTimed, exitTimed;
    private long tabPressedAt, commerceExitedAt;

    void update(Object level, Object player, boolean commerce, boolean focused, long now) {
        boolean inWorld = level != null && player != null;
        commerce &= inWorld;
        if (!focused) {
            focusLost();
        } else if (this.level != level || this.player != player || !inWorld) {
            clearReveals();
        } else if (this.commerce != commerce) {
            tabHeld = tabTimed = false;
            exitTimed = !commerce;
            commerceExitedAt = now;
        }
        this.level = level;
        this.player = player;
        this.commerce = commerce;
    }

    void tab(int action, boolean focused, long now) {
        // GLFW synthesizes releases after reporting focus loss; they do not prove Tab came up.
        if (!focused) return;
        if (action == GLFW.GLFW_RELEASE) {
            tabDown = tabHeld = tabBlockedUntilRelease = false;
        } else if (action == GLFW.GLFW_PRESS || action == GLFW.GLFW_REPEAT) {
            if (action == GLFW.GLFW_PRESS && !tabDown && !tabBlockedUntilRelease
                    && !commerce && level != null && player != null) {
                tabPressedAt = now;
                tabHeld = tabTimed = true;
            }
            tabDown = true;
        }
    }

    GameplayDisplay gameplayDisplay(long now, boolean showHud) {
        if (!showHud) return GameplayDisplay.HIDDEN;
        return visible(now) ? GameplayDisplay.PINNED : GameplayDisplay.PICKUP;
    }

    boolean screenBalanceVisible(long now, boolean showHud) {
        return commerce || showHud && visible(now);
    }

    boolean visible(long now) {
        return commerce || tabHeld
                || tabTimed && Rac1BoltHudTime.within(tabPressedAt, now, TAB_NANOS)
                || exitTimed && Rac1BoltHudTime.within(commerceExitedAt, now, Rac1BoltHudTime.VISIBLE_NANOS);
    }

    void focusLost() {
        tabBlockedUntilRelease |= tabDown;
        tabDown = false;
        clearReveals();
    }

    private void clearReveals() { tabHeld = tabTimed = exitTimed = false; }

    void reset() {
        clearReveals();
        tabDown = tabBlockedUntilRelease = false;
        level = player = null;
        commerce = false;
    }
}
