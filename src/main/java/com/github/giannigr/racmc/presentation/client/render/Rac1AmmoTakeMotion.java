package com.github.giannigr.racmc.presentation.client.render;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Retail take at 60 Hz, sampled on Minecraft's 20 Hz particle clock. */
final class Rac1AmmoTakeMotion {
    private static final double STEP = 1.0 / 60.0;
    private static final int STEPS_PER_TICK = 3;
    private static final double ACCELERATION = 24;
    private static final double MAX_SPEED = 64;

    record Sample(Vec3 point, float scale) {
        Sample lerp(Sample next, float partialTick) {
            return new Sample(point.lerp(next.point, partialTick), Mth.lerp(partialTick, scale, next.scale));
        }
    }

    private Sample sample;
    private double riseSpeed = 8;
    private double homingSpeed;
    private boolean arrived;

    Rac1AmmoTakeMotion(Vec3 origin) {
        sample = new Sample(origin, 1.2f);
    }

    Sample sample() { return sample; }
    boolean arrived() { return arrived; }

    void tick(Vec3 target) {
        for (int step = 0; step < STEPS_PER_TICK && !arrived; step++) {
            riseSpeed = Math.max(0, riseSpeed - ACCELERATION * STEP);
            homingSpeed = Math.min(MAX_SPEED, homingSpeed + ACCELERATION * STEP);
            Vec3 raised = sample.point.add(0, riseSpeed * STEP, 0);
            Vec3 to = target.subtract(raised);
            double distance = to.length();
            double travel = homingSpeed * STEP;
            if (distance <= travel) {
                sample = new Sample(target, 0f);
                arrived = true;
                return;
            }
            Vec3 next = raised.add(to.scale(travel / distance));
            float goal = (float) Mth.clamp((distance - travel) / (0.5 * homingSpeed + .01), .3, 1);
            float scale = sample.scale + Mth.clamp(goal - sample.scale, -.1f, .1f);
            sample = new Sample(next, scale);
        }
    }
}
