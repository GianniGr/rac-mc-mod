package com.github.giannigr.racmc.gameplay.weapons.devastator;

final class DevastatorTiming {
    // Both L01 releases: class 157 sequence 0 at key16 8 and 136, half a key
    // per original update. ReRAC crosses them on advances 2 and 18.
    static final int EQUIP_FIRST_TICK = 1;
    static final int EQUIP_SECOND_TICK = 6;

    // At 20 TPS, the first whole tick past 22 canonical counts is 8;
    // ceiling 35 counts gives a 12-tick minimum between shots or dry attempts.
    static final int READY_TICKS = 8;
    static final int INTERVAL_TICKS = 12;

    private long nextAttempt = Long.MIN_VALUE;

    boolean canAttempt(long now, long equippedAt) {
        return now - equippedAt >= READY_TICKS && now >= nextAttempt;
    }

    void beginAttempt(long now) {
        // Guard same-tick callbacks and bound retries while the muzzle stays obstructed.
        nextAttempt = now + 2;
    }

    void lockout(long now) {
        nextAttempt = now + INTERVAL_TICKS;
    }

    boolean coolingDown(long now) {
        return now < nextAttempt;
    }
}
