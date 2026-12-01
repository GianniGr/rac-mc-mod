package com.github.giannigr.racmc.client.gold;

import static com.github.giannigr.racmc.gold.Rac1GoldBoltNetwork.STAGE_TICKS;

/** Project a bounded authoritative tick age without rewinding on local time corrections. */
final class Rac1GoldBoltStageClock {
    private final long startTick;
    private float age;

    Rac1GoldBoltStageClock(long startTick, int initialAge) {
        this.startTick = startTick;
        this.age = initialAge;
    }

    static int ageAtReceipt(long startTick, long currentTick) {
        if (startTick < 0 || currentTick < 0) return STAGE_TICKS;
        return (int) Math.clamp(currentTick - startTick, 0, STAGE_TICKS);
    }

    float age(long tick, float partial) {
        if (tick >= startTick) {
            float whole = Math.min(STAGE_TICKS, tick - startTick);
            float fraction = Float.isFinite(partial) ? Math.clamp(partial, 0, 1) : 0;
            age = Math.max(age, Math.min(STAGE_TICKS, whole + fraction));
        }
        return age;
    }
}
