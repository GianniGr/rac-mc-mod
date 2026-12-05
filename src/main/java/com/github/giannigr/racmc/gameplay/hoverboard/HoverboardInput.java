package com.github.giannigr.racmc.gameplay.hoverboard;

/** Mount-scoped intentions. A heartbeat never carries a transform or a target entity. */
final class HoverboardInput {
    static final int ACTIVE = 1;
    static final int FORWARD = 2;
    static final int BRAKE = 4;
    static final int LEFT = 8;
    static final int RIGHT = 16;
    static final int JUMP = 32;
    static final int BOOST = 64;
    static final int EXIT = 128;
    private static final int MASK = ACTIVE | FORWARD | BRAKE | LEFT | RIGHT | JUMP | BOOST | EXIT;
    private static final int TIMEOUT = 5;

    record Keys(boolean active, boolean forward, boolean brake, int steer, boolean jumpHeld,
                boolean jumpPressed, boolean boost, boolean exitPressed) {}

    private long sequence;
    private long lastTick;
    private int flags;
    private int armed;

    boolean accept(long nextSequence, int nextFlags, long now) {
        if (nextSequence <= sequence || (nextFlags & ~MASK) != 0
                || (nextFlags != 0 && (nextFlags & ACTIVE) == 0)) return false;
        if (now - lastTick > TIMEOUT || nextFlags == 0) armed = 0;
        sequence = nextSequence;
        lastTick = now;
        flags = nextFlags;
        return true;
    }

    Keys sample(long now) {
        if (now - lastTick > TIMEOUT || (flags & ACTIVE) == 0) {
            armed = 0;
            return new Keys(false, false, false, 0, false, false, false, false);
        }
        int pressed = armed & flags;
        armed = ~flags & (JUMP | EXIT);
        return new Keys(true, (flags & FORWARD) != 0, (flags & BRAKE) != 0,
                ((flags & RIGHT) != 0 ? 1 : 0) - ((flags & LEFT) != 0 ? 1 : 0),
                (flags & JUMP) != 0, (pressed & JUMP) != 0, (flags & BOOST) != 0,
                (pressed & EXIT) != 0);
    }
}
