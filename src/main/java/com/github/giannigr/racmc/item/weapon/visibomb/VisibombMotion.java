package com.github.giannigr.racmc.item.weapon.visibomb;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Source time is 60 Hz. Minecraft advances three source counts per server tick. */
public final class VisibombMotion {
    public static final int FLIGHT_TICKS = 1000;
    public static final int REARM_TICKS = 20;
    public static final int FIRST_STEER_TICK = 2;
    public static final int OWNER_COLLISION_TICK = 14;
    public static final int RANGE = 48;
    public static final int LEASE_TICKS = 8;
    public static final double BLAST_RADIUS = 4;
    public static final float DAMAGE = 6 * 5 * 1.5F;
    static final double CRUISE = 24.0 / 20;
    static final double BOOST = 34.0 / 20;
    private static final float TURN = .7F * 3;
    private static final float MAX_PITCH = 89.9F;
    private static final float STEER_EASE = 1 - .9F * .9F * .9F;

    record Flight(float yaw, float pitch, float horizontal, float vertical, double speed, double targetSpeed) {
        static Flight launch(float yaw, float pitch) {
            return new Flight(Mth.wrapDegrees(yaw), Mth.clamp(pitch, -MAX_PITCH, MAX_PITCH), 0, 0, 0, CRUISE);
        }

        Flight advance(int age, int turn, int climb, boolean boost) {
            float x = Mth.lerp(STEER_EASE, horizontal, turn);
            float y = Mth.lerp(STEER_EASE, vertical, climb);
            double target = Mth.lerp(STEER_EASE, targetSpeed, boost ? BOOST : CRUISE);
            double nextSpeed = Mth.lerp(1 - .99 * .99 * .99, speed, target);
            float nextYaw = age >= FIRST_STEER_TICK ? Mth.wrapDegrees(yaw + TURN * x) : yaw;
            float nextPitch = age >= FIRST_STEER_TICK ? Mth.clamp(pitch - TURN * y, -MAX_PITCH, MAX_PITCH) : pitch;
            return new Flight(nextYaw, nextPitch, x, y, nextSpeed, target);
        }

        Vec3 direction() { return Vec3.directionFromRotation(pitch, yaw).normalize(); }
    }

    public static Vec3 muzzle(Player owner) {
        return muzzle(owner.getEyePosition(), owner.getYRot(), owner.getXRot(), owner.getMainArm() == HumanoidArm.LEFT);
    }

    public static Vec3 muzzle(Vec3 eye, float yaw, float pitch, boolean left) {
        Vec3 view = Vec3.directionFromRotation(pitch, yaw).normalize();
        Vec3 right = Vec3.directionFromRotation(0, yaw + 90).normalize();
        Vec3 up = right.cross(view).normalize();
        return eye.add(view.scale(.68)).add(right.scale(left ? -.24 : .24)).subtract(up.scale(.30));
    }
}
