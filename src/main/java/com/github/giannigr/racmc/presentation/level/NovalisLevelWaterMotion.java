package com.github.giannigr.racmc.presentation.level;

/** Strip animation in source units. ReRAC ae1e343, world_animation.md §1. */
final class NovalisLevelWaterMotion {
    private NovalisLevelWaterMotion() {}

    static int wobbleGroup(float x, float y) {
        return ((Float.floatToRawIntBits(x) + Float.floatToRawIntBits(y)) >>> 16) & 7;
    }

    static double wobbleAngle(int group, int phaseStep, double sourceFrame) {
        double phase = (sourceFrame % 512) * (phaseStep & 0xffffff);
        return ((group * 64 + phase) % 512) * (Math.PI / 256) - Math.PI;
    }

    static double scroll(float speed, float direction, double sourceFrame) {
        return (sourceFrame * speed * direction) % 1;
    }

    static double bobWeight(double sourceFrame) {
        return 0.5 + 0.5 * Math.sin((sourceFrame % 64 - 32) * (Math.PI / 32));
    }

    static double height(double z0, double z1, double weight) {
        return z0 * weight + z1 * (1 - weight);
    }
}
