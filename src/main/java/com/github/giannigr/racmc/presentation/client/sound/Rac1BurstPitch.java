package com.github.giannigr.racmc.presentation.client.sound;

import net.minecraft.util.RandomSource;

/** Client approximation shared with the Decoy burst; the console pitch curve is unverified. */
public final class Rac1BurstPitch {
    private Rac1BurstPitch() {}

    public static float sample(int bendPercent, RandomSource random) {
        if (bendPercent == 0) return 1;
        double bend = (random.nextDouble() * 2 - 1) * bendPercent / 100;
        return (float) Math.pow(2, bend / 6);
    }
}
