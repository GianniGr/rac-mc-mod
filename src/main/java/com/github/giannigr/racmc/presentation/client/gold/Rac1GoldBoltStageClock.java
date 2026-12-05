package com.github.giannigr.racmc.presentation.client.gold;

import static com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork.STAGE_TICKS;

/** Project a bounded authoritative tick age without rewinding on local time corrections. */
final class Rac1GoldBoltStageClock {
    // The usual release is the matching server end. Keep a bounded fallback when it is absent.
    private static final int END_PACKET_GRACE_TICKS = 10;
    private final long startTick;
    private int localAge;
    private float age;

    Rac1GoldBoltStageClock(long startTick, int initialAge) {
        this.startTick = startTick;
        this.localAge = initialAge;
        this.age = initialAge;
    }

    static int ageAtReceipt(long startTick, long currentTick) {
        if (startTick < 0 || currentTick < 0) return STAGE_TICKS;
        return (int) Math.clamp(currentTick - startTick, 0, STAGE_TICKS);
    }

    float age(long tick, float partial) {
        float whole = Math.max(localAge, ageAtReceipt(startTick, tick));
        float fraction = Float.isFinite(partial) ? Math.clamp(partial, 0, 1) : 0;
        age = Math.max(age, Math.min(STAGE_TICKS, whole + fraction));
        return age;
    }

    void tick() {
        if (!timedOut()) localAge++;
    }

    boolean timedOut() {
        return localAge >= STAGE_TICKS + END_PACKET_GRACE_TICKS;
    }
}
