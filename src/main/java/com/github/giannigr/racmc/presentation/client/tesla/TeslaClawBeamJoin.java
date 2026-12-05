package com.github.giannigr.racmc.presentation.client.tesla;

import java.util.function.BiPredicate;
import net.minecraft.world.phys.Vec3;

/** A visual-only offset that converges to the accepted beam, including its unchanged endpoint. */
final class TeslaClawBeamJoin {
    static final int CHAIN_POINTS = 20;
    private static final double MAX_NEAR = 1.4, MAX_OFFSET = .9;

    record Join(Vec3 offset, double distance) {
        Vec3 point(Vec3 nativePoint, double along) {
            double t = Math.clamp(along / distance, 0, 1);
            return nativePoint.add(offset.scale(1 - t * t * (3 - 2 * t)));
        }

        boolean covers(int index, double length) {
            return index <= Math.ceil(distance / length * (CHAIN_POINTS - 1));
        }
    }

    private TeslaClawBeamJoin() {}

    static Join choose(Vec3 start, Vec3 end, Vec3 emitter, Vec3 camera, Vec3 eye, BiPredicate<Vec3, Vec3> clear) {
        if (emitter == null || !finite(emitter)) return null;
        var ray = end.subtract(start);
        double length = ray.length();
        double near = Math.min(MAX_NEAR, length * .75);
        var offset = emitter.subtract(start);
        if (length < .5 || offset.lengthSqr() > MAX_OFFSET * MAX_OFFSET
                || offset.dot(ray.scale(1 / length)) > near * .55 || !clear.test(camera, emitter)
                || (!camera.equals(eye) && !clear.test(eye, emitter))
                || !clear.test(emitter, start)) return null;

        var join = new Join(offset, near);
        Vec3 previous = emitter;
        for (int i = 1; i < CHAIN_POINTS && join.covers(i, length); i++) {
            double progress = i / (double) (CHAIN_POINTS - 1);
            double along = progress * length;
            Vec3 point = join.point(start.lerp(end, progress), along);
            if (!clear.test(previous, point)) return null;
            previous = point;
        }
        return join;
    }

    private static boolean finite(Vec3 p) {
        return Double.isFinite(p.x) && Double.isFinite(p.y) && Double.isFinite(p.z);
    }
}
