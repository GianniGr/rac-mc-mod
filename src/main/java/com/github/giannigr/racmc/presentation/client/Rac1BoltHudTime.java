package com.github.giannigr.racmc.presentation.client;

/** Owner's deliberate four-second timeout, measured on a monotonic wall clock, including menus. */
public final class Rac1BoltHudTime {
    static final long VISIBLE_NANOS = 4_000_000_000L;
    private Rac1BoltHudTime() {}
    public static boolean visible(long pickupNanos, long now) {
        return pickupNanos != 0 && within(pickupNanos, now, VISIBLE_NANOS);
    }

    static boolean within(long start, long now, long duration) {
        long elapsed = now - start;
        return elapsed >= 0 && elapsed < duration;
    }
}
