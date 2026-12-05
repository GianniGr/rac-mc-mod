package com.github.giannigr.racmc.presentation.client.devastator;

import java.util.function.BiPredicate;
import java.util.function.Predicate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Cosmetic join using only the accepted edge and the current native interpolation. */
final class DevastatorLaunchVisual {
    static final int TICKS = 6;
    static final double TAIL = .412657;
    static final double NOSE = .435554;
    static final double RADIUS = .17854;
    // At full size the grip-to-lip distance plus the rocket tail already spans 1.85 blocks.
    // The remaining allowance covers the measured native-palm/eye gap, including crouch.
    private static final double MAX_OFFSET = 2.5;
    private static final double MAX_TRAVEL = 1.5 * MAX_OFFSET + .55;

    record Flight(Vec3 center, Vec3 heading, Vec3 exhaust, float scale) {}

    private DevastatorLaunchVisual() {}

    static boolean inWindow(double age, Vec3 launch, Vec3 nativeCenter) {
        return age < TICKS && nativeCenter.distanceToSqr(launch) < MAX_TRAVEL * MAX_TRAVEL;
    }

    static Flight join(Vec3 launch, Vec3 acceptedAim, Vec3 nativeCenter, Vec3 nativeHeading,
                       DevastatorMuzzleView.Socket socket, Vec3 eye, double age,
                       BiPredicate<Vec3, Vec3> clear, Predicate<AABB> empty) {
        if (socket == null || socket.bore().dot(acceptedAim) < .5 || !inWindow(age, launch, nativeCenter)) return null;
        var lip = socket.lip();
        var startCenter = lip.add(socket.bore().scale(TAIL * socket.scale()));
        var offset = startCenter.subtract(launch);
        if (offset.lengthSqr() > MAX_OFFSET * MAX_OFFSET) return null;
        // The extra travel for a long forward offset prevents the join from pulling
        // the missile backwards as it eases back to its tracked center.
        double travel = Math.max(1.5, 1.5 * offset.dot(acceptedAim) + .55);
        double t = Math.clamp(Math.max(nativeCenter.distanceTo(launch) / travel, age - (TICKS - 1)), 0, 1);
        if (t == 1) return null;
        double weight = 1 - t * t * (3 - 2 * t);
        var center = nativeCenter.add(offset.scale(weight));
        var heading = nativeHeading.lerp(socket.bore(), weight).normalize();
        float scale = (float) (1 + (socket.scale() - 1) * weight);
        var tail = center.subtract(heading.scale(TAIL * scale));
        var exhaust = center.lerp(tail, weight);
        if (!clear.test(eye, lip) || !clear.test(launch, lip) || !clear.test(nativeCenter, center)
                || !clear.test(lip, tail) || !empty.test(bounds(center, heading, scale))) return null;
        return new Flight(center, heading, exhaust, scale);
    }

    static AABB bounds(Vec3 center, Vec3 heading, float scale) {
        return new AABB(center.subtract(heading.scale(TAIL * scale)), center.add(heading.scale(NOSE * scale)))
                .inflate(scale * crossSection(heading.x), scale * crossSection(heading.y),
                        scale * crossSection(heading.z));
    }

    private static double crossSection(double component) {
        return RADIUS * Math.sqrt(Math.max(0, 1 - component * component));
    }
}
