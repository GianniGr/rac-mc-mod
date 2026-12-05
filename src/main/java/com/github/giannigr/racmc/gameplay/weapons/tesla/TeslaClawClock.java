package com.github.giannigr.racmc.gameplay.weapons.tesla;

/** Source time is expressed in 60 Hz counts; one Minecraft update advances three. */
final class TeslaClawClock {
    static final int COUNTS_PER_TICK = 3;
    static final int WARMUP_COUNTS = 16;
    static final int AMMO_COUNTS = 10;
    static final int TARGET_GUARD_WAKES = 5;
    // Both discs advance the draw track at ten keys per second: 8/16 and 114/16.
    static final int DRAW_FIRST_SOUND_TICKS = 1;
    static final int DRAW_FINISH_TICKS = 15;

    private long equippedTick;
    private long lastUpdate = Long.MIN_VALUE;
    private int ammoCountdown;
    private int targetCountdown;
    private int chainCountdown;
    private double reach = 0.8;

    TeslaClawClock(long equippedTick) {
        this.equippedTick = equippedTick;
    }

    void equip(long now) {
        equippedTick = now;
        resetBeam();
    }

    boolean ready(long now) {
        return now - equippedTick >= (WARMUP_COUNTS + COUNTS_PER_TICK - 1) / COUNTS_PER_TICK;
    }

    boolean update(long now) {
        if (now <= lastUpdate || !ready(now)) return false;
        lastUpdate = now;
        return true;
    }

    /** Returns the paid wake offset, or -1 when a previously paid interval covers this update. */
    int step() {
        return step(false);
    }

    int step(boolean gold) {
        int wake = -1;
        for (int i = 0; i < COUNTS_PER_TICK; i++) {
            if (ammoCountdown == 0) {
                wake = i;
                ammoCountdown = AMMO_COUNTS;
                targetCountdown = Math.max(0, targetCountdown - 1);
                chainCountdown = Math.max(0, chainCountdown - 1);
            }
            ammoCountdown--;
            reach += ((gold ? 18 : 12) - reach) * 0.07;
        }
        return wake;
    }

    double reach() {
        return reach;
    }

    boolean targetReady() {
        return targetCountdown == 0;
    }

    void guardTarget() {
        targetCountdown = TARGET_GUARD_WAKES;
    }

    boolean chainReady() {
        return chainCountdown == 0;
    }

    void guardChain() {
        chainCountdown = TARGET_GUARD_WAKES;
    }

    void resetBeam() {
        reach = 0.8;
    }
}
