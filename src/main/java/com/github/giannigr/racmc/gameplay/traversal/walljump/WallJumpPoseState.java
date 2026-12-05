package com.github.giannigr.racmc.gameplay.traversal.walljump;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Source-clock presentation of reconciled owner frames, independent of client-predicted movement. */
final class WallJumpPoseState {
    private static final int WINDUP = NovalisWallJump.WINDUP_STEPS;
    private static final int RECOVER = 20;
    private static final double MOTION_EPSILON = 1e-5;

    private int face = -1;
    private int age;
    private int side;
    private long started;
    private boolean failed;
    private @Nullable WallJumpClient.Pose pose;

    void accept(long tick, int nextFace, int nextAge, Vec3 inward, Vec3 resolved, double verticalStep,
                float bodyYaw) {
        long start = tick - Math.max(0, nextAge - 1) / 3;
        if (nextFace != face || nextAge <= WINDUP && start > started && nextAge <= age) {
            face = nextFace;
            started = start;
            side = side(inward, bodyYaw);
            failed = nextAge > WINDUP + 3;
        } else if (nextAge <= age) {
            return;
        }
        age = nextAge;
        if (age <= WINDUP) {
            pose = failed ? null : new WallJumpClient.Pose(side, age, false);
        } else {
            // The final resolved source substep is carried by this frame. Age alone is not a launch.
            failed |= verticalStep <= 0 || resolved.y <= MOTION_EPSILON || resolved.dot(inward) <= MOTION_EPSILON;
            pose = failed || age >= RECOVER ? null : new WallJumpClient.Pose(side, age, true);
        }
    }

    static int side(Vec3 inward, float yaw) {
        double radians = Math.toRadians(yaw);
        double lateral = inward.x * Math.cos(radians) + inward.z * Math.sin(radians);
        return lateral > .25 ? 1 : lateral < -.25 ? -1 : 0;
    }

    @Nullable WallJumpClient.Pose pose() {
        return pose;
    }

    void suppress() {
        // A temporary owner/correction cannot re-arm a plant from the same advancing arc.
        pose = null;
        failed = true;
    }

    void end() {
        suppress();
        face = -1;
    }
}
