package com.github.giannigr.racmc.presentation.client.crank;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Fail to the ordinary view rather than put a scripted eye through cave walls. */
final class CrankCameraClearance {
    private static final double EYE_RADIUS = .15;

    @FunctionalInterface
    interface RayClear {
        boolean test(Vec3 from, Vec3 to);
    }

    private CrankCameraClearance() {}

    static @Nullable CrankCameraCurve.Pose visible(CrankCameraCurve.Pose desired,
            Vec3 actorEye, Vec3 previousEye, RayClear rays) {
        Vec3 eye = desired.eye();
        if (!finite(eye) || !finite(actorEye) || !finite(previousEye)
                || !rays.test(actorEye, eye) || !rays.test(previousEye, eye)) return null;
        // The small eye cube protects the near plane and checks clearance even at the held view.
        for (int i = 0; i < 8; i++) {
            Vec3 corner = eye.add((i & 1) == 0 ? EYE_RADIUS : -EYE_RADIUS,
                    (i & 2) == 0 ? EYE_RADIUS : -EYE_RADIUS, (i & 4) == 0 ? EYE_RADIUS : -EYE_RADIUS);
            if (!rays.test(actorEye, corner) || !rays.test(eye, corner)) return null;
        }
        return desired;
    }

    private static boolean finite(Vec3 point) {
        return Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z);
    }
}
