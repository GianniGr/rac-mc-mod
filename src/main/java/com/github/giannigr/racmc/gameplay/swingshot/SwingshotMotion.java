package com.github.giannigr.racmc.gameplay.swingshot;

import com.github.giannigr.racmc.gameplay.swingshot.SwingshotTarget.Kind;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** Source60 units at one source unit per block, adapted to native collision between source steps. */
final class SwingshotMotion {
    static final int STEPS_PER_TICK = 3;
    private static final double DT = 1.0 / 60;
    private static final double DT_SQUARED = DT * DT;
    private static final double MAX_STEP = 52 * DT;
    static final long SWING_LOCKOUT = gameTicks(40);
    static final long SWING_MIN_RELEASE = gameTicks(11);
    static final double PULL_MIN_LATCH_DISTANCE = 3.5;
    static final double RETRACT_PER_TICK = 80.0 / 20;
    static final int MAX_RETRACT_TICKS = 8;

    private static final double PULL_SPEED = 27 * DT;
    private static final double PULL_ACCELERATION = 80 * DT_SQUARED;
    private static final double PULL_BRAKE = 42 * DT_SQUARED;
    private static final double PULL_STANDOFF = 1.9;
    private static final double PULL_EXIT_SPEED = 4 * DT;
    private static final double PULL_RELEASE_CAP = 7.0 / 20;

    private static final double SWING_LENGTH = 7;
    private static final double SWING_SPEED = 22 * DT;
    private static final double SWING_SPEED_EASE = 15 * DT_SQUARED;
    private static final double GRAVITY = 40 * DT_SQUARED;
    private static final double FIRST_RISE_GRAVITY = 57 * DT_SQUARED;
    private static final double AIR_DRAG = 1 - .015 * DT;

    private final Kind kind;
    private final Vec3 anchor;
    private final Vec3 kickDirection;
    private Vec3 velocity;
    private double pullSpeed;
    private boolean braking;
    private double ropeLength;
    private double ropeChange;
    private double kickSpeed;
    private boolean firstSwing = true;
    private int steps;

    SwingshotMotion(Kind kind, Vec3 feet, Vec3 anchor, Vec3 nativeVelocity, float yaw) {
        this.kind = kind;
        this.anchor = anchor;
        this.velocity = capNative(nativeVelocity).scale(1.0 / STEPS_PER_TICK);
        this.ropeLength = feet.distanceTo(anchor);
        Vec3 to = anchor.subtract(feet);
        this.kickDirection = to.horizontalDistanceSqr() < 1e-8
                ? Vec3.directionFromRotation(0, yaw) : new Vec3(to.x, 0, to.z).normalize();
    }

    Vec3 next(Vec3 feet, float yaw, int directions) {
        steps++;
        return cap(kind == Kind.PULL ? pull(feet) : swing(feet, yaw, directions), MAX_STEP);
    }

    private Vec3 pull(Vec3 feet) {
        Vec3 to = anchor.subtract(feet);
        double room = Math.max(0, to.length() - PULL_STANDOFF);
        pullSpeed = braking ? Math.max(0, pullSpeed - PULL_BRAKE)
                : Math.min(PULL_SPEED, pullSpeed + PULL_ACCELERATION);
        double eta = velocity.lengthSqr() > 0 ? to.length() / velocity.length() : 60;
        double discriminant = pullSpeed * pullSpeed - 2 * PULL_BRAKE * room;
        if (discriminant >= 0 && room > 0 && pullSpeed > 0) {
            // Smaller positive root of the source position equation (stable near the target).
            eta = 2 * room / (pullSpeed + Math.sqrt(discriminant));
            braking = true;
        }
        Vec3 step = to.normalize().scale(Math.min(pullSpeed, room))
                .add(0, -29 * DT_SQUARED * Math.max(0, 30 - eta), 0);
        // Retain a hard radial stop even when the settling term points into the standoff sphere.
        double after = to.subtract(step).length();
        return after < PULL_STANDOFF
                ? to.subtract(to.subtract(step).normalize().scale(PULL_STANDOFF))
                : step;
    }

    private Vec3 swing(Vec3 feet, float yaw, int directions) {
        Vec3 to = anchor.subtract(feet);
        Vec3 predicted = velocity.add(0, -GRAVITY, 0);
        if (firstSwing && predicted.y > 0) predicted = predicted.add(0, -FIRST_RISE_GRAVITY, 0);
        predicted = predicted.scale(AIR_DRAG);
        if (to.y > 0 && steps > 40) {
            predicted = predicted.add(pump(yaw, directions).scale(.21 * DT));
        }
        if (firstSwing && to.y > 0) {
            double error = Math.max(0, 14 * DT - predicted.horizontalDistance());
            kickSpeed = Math.max(0, kickSpeed + .047 * error - .3 * kickSpeed);
            predicted = predicted.add(kickDirection.scale(Math.min(error, kickSpeed)));
        }
        double speed = predicted.length();
        if (speed > SWING_SPEED) predicted = predicted.scale(Math.max(SWING_SPEED, speed - SWING_SPEED_EASE) / speed);

        double ropeError = SWING_LENGTH - ropeLength;
        double changeLimit = Math.min(11 * DT, Math.abs(ropeError));
        ropeChange = Mth.clamp(ropeChange + .025 * ropeError - .33 * ropeChange, -changeLimit, changeLimit);
        ropeLength += ropeChange;
        Vec3 end = predicted.subtract(to);
        // The rope can shorten or keep a taut arc, but cannot push a player outward when slack.
        return cap(end, ropeLength).add(to);
    }

    private static Vec3 pump(float yaw, int flags) {
        int forward = pressed(flags, SwingshotNetwork.FORWARD) - pressed(flags, SwingshotNetwork.BACK);
        int right = pressed(flags, SwingshotNetwork.RIGHT) - pressed(flags, SwingshotNetwork.LEFT);
        Vec3 heading = Vec3.directionFromRotation(0, yaw);
        return heading.scale(forward).add(-heading.z * right, 0, heading.x * right).normalize();
    }

    private static int pressed(int flags, int key) {
        return (flags & key) != 0 ? 1 : 0;
    }

    void resolved(Vec3 actual) {
        if (kind == Kind.SWING && velocity.y < 0 && actual.y > 0) firstSwing = false;
        velocity = actual;
    }

    boolean arrived(Vec3 feet) {
        return kind == Kind.PULL && (feet.distanceTo(anchor) <= PULL_STANDOFF + 1e-5
                || braking && pullSpeed < PULL_EXIT_SPEED);
    }

    Vec3 releaseVelocity(Vec3 nativeVelocity) {
        Vec3 released = kind == Kind.PULL ? cap(nativeVelocity, PULL_RELEASE_CAP) : capNative(nativeVelocity);
        return checkpointVelocity(released);
    }

    /** Match the per-axis cutoff in LivingEntity.aiStep for velocities handed to native travel. */
    static Vec3 checkpointVelocity(Vec3 velocity) {
        return new Vec3(nativeAxis(velocity.x), nativeAxis(velocity.y), nativeAxis(velocity.z));
    }

    private static double nativeAxis(double velocity) {
        return Math.abs(velocity) < LivingEntity.MIN_MOVEMENT_DISTANCE ? 0 : velocity;
    }

    static double hookSpeed(Kind kind, double distance, boolean highAir, long heldTicks) {
        if (kind == Kind.PULL) return (highAir ? 48 : 24) * DT;
        return distance / (heldTicks < gameTicks(30) ? 5 : 7);
    }

    static long latchTicks(Kind kind) {
        return kind == Kind.PULL ? gameTicks(5) : 1;
    }

    private static long gameTicks(int sourceSteps) {
        return (sourceSteps + STEPS_PER_TICK - 1) / STEPS_PER_TICK;
    }

    static boolean bounded(Vec3 step) {
        return step.lengthSqr() <= MAX_STEP * MAX_STEP + 1e-8;
    }

    static Vec3 capNative(Vec3 velocity) {
        return SwingshotFrame.validPoint(velocity) ? cap(velocity, MAX_STEP * STEPS_PER_TICK) : Vec3.ZERO;
    }

    private static Vec3 cap(Vec3 vector, double length) {
        double squared = vector.lengthSqr();
        return squared > length * length ? vector.scale(length / Math.sqrt(squared)) : vector;
    }
}
