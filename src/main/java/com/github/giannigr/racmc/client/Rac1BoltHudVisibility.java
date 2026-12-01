package com.github.giannigr.racmc.client;

import org.lwjgl.glfw.GLFW;

/** Client-local reveals. Pickup animation and timestamps live separately. */
final class Rac1BoltHudVisibility {
    private static final long TAB_NANOS = 2_000_000_000L;
    private Object level, player;
    private boolean commerce;
    private boolean tabHeld, tabTimed, exitTimed;
    private long tabPressedAt, commerceExitedAt;

    void update(Object level, Object player, boolean commerce, boolean focused, long now) {
        boolean inWorld = level != null && player != null;
        commerce &= inWorld;
        if (this.level != level || this.player != player || !inWorld || !focused) {
            clearTransient();
        } else if (this.commerce != commerce) {
            tabHeld = tabTimed = false;
            exitTimed = !commerce;
            commerceExitedAt = now;
        }
        this.level = level;
        this.player = player;
        this.commerce = commerce;
    }

    void tab(int action, long now) {
        if (action == GLFW.GLFW_RELEASE) {
            tabHeld = false;
        } else if (action == GLFW.GLFW_PRESS && !commerce && !tabHeld && level != null && player != null) {
            tabPressedAt = now;
            tabHeld = tabTimed = true;
        }
    }

    boolean visible(long now) {
        return commerce || tabHeld
                || tabTimed && Rac1BoltHudTime.within(tabPressedAt, now, TAB_NANOS)
                || exitTimed && Rac1BoltHudTime.within(commerceExitedAt, now, Rac1BoltHudTime.VISIBLE_NANOS);
    }

    void clearTransient() { tabHeld = tabTimed = exitTimed = false; }

    void reset() {
        clearTransient();
        level = player = null;
        commerce = false;
    }
}
