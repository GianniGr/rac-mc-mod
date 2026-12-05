package com.github.giannigr.racmc.gameplay.weapons.ryno;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Canonical 60 Hz counts; missile integration uses three source steps per game tick. */
public final class RynoBallistics {
    public static final int SALVO_SIZE = 7;
    public static final int SHOT_TICKS = 3;
    public static final int RECOVERY_TICKS = 20;
    public static final int LIFE_COUNTS = 250;
    public static final int STEPS_PER_TICK = 3;
    public static final float DAMAGE = 3 * 5 * 1.5f;
    static final double MAX_RANGE = 200;
    static final double SPEED_LIMIT = 20d / 60;
    private static final double TURN_SPRING = Math.PI / 60;

    private RynoBallistics() {}

    public static float modelScale(float gameAge) {
        return (float) (1 - .75 * Math.pow(.95, Math.max(0, gameAge) * STEPS_PER_TICK));
    }

    static double accelerate(double speed) { return speed + (SPEED_LIMIT - speed) * .1; }

    static double wobble(double current, double targetDistance) {
        return targetDistance < 6 ? current * targetDistance / 6 : Math.min(.9, current + .1);
    }

    /** Heading and angular velocity stay separate from the displaced visible path. */
    static final class Flight {
        Vec3 center;
        double yaw, pitch, yawSpeed, pitchSpeed, speed, wobble, phaseA, phaseB, rateA, rateB;

        Flight(Vec3 start, Vec3 direction, double phaseA, double phaseB, double rateA, double rateB) {
            center = start;
            yaw = yaw(direction);
            pitch = pitch(direction);
            this.phaseA = phaseA;
            this.phaseB = phaseB;
            this.rateA = rateA;
            this.rateB = rateB;
        }

        void advance(int age, Vec3 aim, Vec3 targetMotion) {
            speed = accelerate(speed);
            if (age > 5) steer(age, aim, targetMotion);
            center = center.add(heading().scale(speed));
            phaseB += rateB;
            phaseA += rateA + Math.sin(phaseB) * .15;
        }

        private void steer(int age, Vec3 aim, Vec3 targetMotion) {
            if (aim == null) {
                wobble = wobble(wobble, Double.POSITIVE_INFINITY);
                yaw += Math.cos(phaseA) * .05;
                if (age > 100) pitch += Math.sin(phaseA) * .04;
                return;
            }
            Vec3 offset = aim.subtract(center);
            wobble = wobble(wobble, offset.length());
            double lead = intercept(speed, targetMotion, offset);
            if (lead <= 0) return;
            Vec3 toward = offset.add(targetMotion.scale(lead));
            yawSpeed += wrap(yaw(toward) - yaw) * TURN_SPRING;
            pitchSpeed += wrap(pitch(toward) - pitch) * TURN_SPRING;
            yaw = wrap(yaw + yawSpeed);
            pitch = wrap(pitch + pitchSpeed);
        }

        Vec3 heading() {
            return new Vec3(Math.sin(yaw) * Math.cos(pitch), Math.sin(pitch),
                    Math.cos(yaw) * Math.cos(pitch));
        }

        Vec3 path(double radius) {
            Vec3 forward = heading();
            Vec3 across = new Vec3(Math.cos(yaw), 0, -Math.sin(yaw));
            Vec3 up = forward.cross(across);
            double radial = radius * Math.cos(phaseB);
            return center.add(across.scale(radial * Math.sin(phaseA))).add(up.scale(radial * Math.cos(phaseA)));
        }

        void align(Vec3 displacement) {
            if (displacement.lengthSqr() < 1e-10) return;
            yaw = yaw(displacement);
            pitch = pitch(displacement);
            yawSpeed = pitchSpeed = 0;
        }
    }

    /** Earliest positive meeting time, in source counts, or zero when no intercept exists. */
    static double intercept(double speed, Vec3 targetMotion, Vec3 offset) {
        double a = targetMotion.lengthSqr() - speed * speed;
        double b = 2 * targetMotion.dot(offset);
        double c = offset.lengthSqr();
        if (Math.abs(a) < 1e-9) return Math.abs(b) < 1e-9 ? 0 : Math.max(0, -c / b);
        double discriminant = b * b - 4 * a * c;
        if (discriminant < 0) return 0;
        double root = Math.sqrt(discriminant);
        double one = (-b - root) / (2 * a);
        double two = (-b + root) / (2 * a);
        return one > 0 && two > 0 ? Math.min(one, two) : Math.max(0, Math.max(one, two));
    }

    static double yaw(Vec3 direction) { return Math.atan2(direction.x, direction.z); }
    static double pitch(Vec3 direction) { return Math.atan2(direction.y, direction.horizontalDistance()); }
    static double wrap(double radians) { return Math.toRadians(Mth.wrapDegrees(Math.toDegrees(radians))); }
}
