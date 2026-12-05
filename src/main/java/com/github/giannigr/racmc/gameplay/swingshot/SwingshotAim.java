package com.github.giannigr.racmc.gameplay.swingshot;

import java.util.List;
import java.util.function.Predicate;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Source-inspired angle-weighted selection using the native synced view rather than a separate look mode. */
final class SwingshotAim {
    private static final double PULL_RANGE = 30;
    private static final double SWING_RANGE = 16;
    private static final double PULL_MIN_HORIZONTAL = 4;
    private static final double SWING_MAX_ABOVE = 3;

    private SwingshotAim() {}

    static SwingshotTarget select(Vec3 feet, Vec3 eye, float yaw, float pitch, boolean swingFall,
                                 List<SwingshotTarget> targets, Predicate<SwingshotTarget> clear) {
        SwingshotTarget pull = null;
        SwingshotTarget swing = null;
        double pullScore = Double.POSITIVE_INFINITY;
        double swingScore = Double.POSITIVE_INFINITY;
        for (SwingshotTarget target : targets) {
            double score = score(feet, eye, yaw, pitch, swingFall, target);
            if (target.kind() == SwingshotTarget.Kind.PULL && score < pullScore) {
                pull = target;
                pullScore = score;
            } else if (target.kind() == SwingshotTarget.Kind.SWING && score < swingScore) {
                swing = target;
                swingScore = score;
            }
        }
        // The source scores one candidate per kind, then checks LOS for that winner only.
        boolean pullUsable = pull != null && clear.test(pull);
        boolean swingUsable = swing != null && clear.test(swing);
        if (swingUsable && (!pullUsable || swingScore < pullScore)) return swing;
        return pullUsable ? pull : null;
    }

    static double score(Vec3 feet, Vec3 eye, float yaw, float pitch, boolean swingFall, SwingshotTarget target) {
        Vec3 fromFeet = target.anchor().subtract(feet);
        double distance = fromFeet.length();
        boolean pull = target.kind() == SwingshotTarget.Kind.PULL;
        if (!Double.isFinite(distance) || distance > range(target.kind())
                || pull && fromFeet.horizontalDistanceSqr() < PULL_MIN_HORIZONTAL * PULL_MIN_HORIZONTAL
                || !pull && -fromFeet.y > SWING_MAX_ABOVE) return Double.POSITIVE_INFINITY;

        Vec3 fromEye = target.anchor().subtract(eye);
        double targetYaw = fromEye.horizontalDistanceSqr() < 1e-8
                ? yaw : Math.toDegrees(Math.atan2(-fromEye.x, fromEye.z));
        double targetPitch = Math.toDegrees(-Math.atan2(fromEye.y, fromEye.horizontalDistance()));
        double yawError = Math.abs(Mth.wrapDegrees(targetYaw - yaw));
        double pitchError = Math.abs(targetPitch - pitch);
        double maxYaw = pull ? 30 : swingFall ? 70 : 45;
        if (yawError > maxYaw || !pull && pitchError > (swingFall ? 65 : 45)) return Double.POSITIVE_INFINITY;
        return distance * (1 + Math.toRadians(yawError));
    }

    static double range(SwingshotTarget.Kind kind) {
        return kind == SwingshotTarget.Kind.PULL ? PULL_RANGE : SWING_RANGE;
    }
}
