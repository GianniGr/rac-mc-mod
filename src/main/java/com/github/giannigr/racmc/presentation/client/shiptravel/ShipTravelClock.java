package com.github.giannigr.racmc.presentation.client.shiptravel;

import java.util.random.RandomGenerator;

/** Source-display ticks, independent of world ticks, frame rate and cue length. */
final class ShipTravelClock {
    static final int APPROACH = 4;
    private static final long NANOS_PER_SECOND = 1_000_000_000L;
    private static final long MAX_FRAME_NANOS = NANOS_PER_SECOND / 4;

    record Frame(int variant, int tick, float fraction, float black) {}

    @FunctionalInterface
    interface TickListener {
        void entered(int variant, int tick);
    }

    private final int[] variants;
    private final int[] endTicks;
    private final int sourceHz;
    private final int endFadeTicks;
    private long previousNanos;
    private long subTick;
    private boolean started;
    private int shot;
    private int tick;
    private int endFade;

    ShipTravelClock(int sourceHz, int[] endTicks, int[] variants) {
        if ((sourceHz != 50 && sourceHz != 60) || endTicks.length != 5
                || (variants.length != 1 && variants.length != 3)
                || variants[variants.length - 1] != APPROACH) {
            throw new IllegalArgumentException("Invalid ship travel timeline");
        }
        if (variants.length == 3 && (variants[0] < 0 || variants[0] >= APPROACH
                || variants[1] < 0 || variants[1] >= APPROACH || variants[0] == variants[1])) {
            throw new IllegalArgumentException("Ordinary flight needs two distinct shared shots");
        }
        for (int end : endTicks) {
            if (end < 2 || end > 288) {
                throw new IllegalArgumentException("Invalid ship travel duration");
            }
        }
        this.sourceHz = sourceHz;
        this.endTicks = endTicks.clone();
        this.variants = variants.clone();
        this.endFadeTicks = sourceHz / 10;
    }

    static int[] ordinary(RandomGenerator random) {
        int first = random.nextInt(APPROACH);
        int next = (first + 1 + random.nextInt(APPROACH - 1)) % APPROACH;
        return new int[]{first, next, APPROACH};
    }

    boolean finished() {
        return endFade >= endFadeTicks;
    }

    /** Visit every entered (variant, raw tick) in order, even during an irregular render frame. */
    Frame advance(long now, TickListener enterTick) {
        if (finished()) return null;
        if (!started) {
            started = true;
            previousNanos = now;
            enterTick.entered(variants[shot], tick);
        }
        long elapsed = Math.max(0L, now - previousNanos);
        previousNanos = now;
        // A debugger stop or long main-thread stall must not blast through several cue starts at once.
        subTick += Math.min(elapsed, MAX_FRAME_NANOS) * sourceHz;
        while (subTick >= NANOS_PER_SECOND && endFade < endFadeTicks) {
            subTick -= NANOS_PER_SECOND;
            if (tick + 1 < endTicks[variants[shot]]) {
                tick++;
            } else if (shot + 1 < variants.length) {
                shot++;
                tick = 0;
            } else {
                endFade++;
                continue;
            }
            enterTick.entered(variants[shot], tick);
        }
        if (endFade >= endFadeTicks) return new Frame(variants[shot], tick, 0, 1);
        float fraction = (float) subTick / NANOS_PER_SECOND;
        float black = shot == 0 ? Math.max(0, 1 - (tick + fraction) / 4) : 0;
        if (endFade != 0) {
            // Hold the final authored image while conceding the private screen back to the client.
            black = (endFade - 1 + fraction) / (endFadeTicks - 1);
            fraction = 0;
        }
        return new Frame(variants[shot], tick, fraction, black);
    }
}
