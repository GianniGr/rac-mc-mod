package com.github.giannigr.racmc.presentation.audio.level;

import java.util.Arrays;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Client observation only: a discontinuity never stands in for a walk through a volume. */
final class NovalisMusicRoute {
    private static final double MAX_STEP_SQUARED = 4 * 4;
    private static final double REARM_MARGIN = 0.05;

    record Sample(boolean relocated, NovalisMusicBox.Request request) {}

    private final List<NovalisMusicBox> boxes;
    private final boolean[] armed;
    private final boolean[] rearmBlocked;
    private Vec3 previous;

    NovalisMusicRoute(List<NovalisMusicBox> boxes) {
        this.boxes = List.copyOf(boxes);
        armed = new boolean[boxes.size()];
        rearmBlocked = new boolean[boxes.size()];
    }

    Sample sample(Vec3 feet) {
        if (!Double.isFinite(feet.x) || !Double.isFinite(feet.y) || !Double.isFinite(feet.z)) {
            reset();
            return new Sample(true, null);
        }
        boolean relocated = previous != null && feet.distanceToSqr(previous) > MAX_STEP_SQUARED;
        if (relocated) reset();
        previous = feet;
        if (relocated) return new Sample(true, null);

        NovalisMusicBox.Request chosen = null;
        for (int i = 0; i < boxes.size(); i++) {
            var box = boxes.get(i);
            Vec3 local = box.local(feet);
            double extent = NovalisMusicBox.extent(local);
            if (extent <= 1) {
                if (!rearmBlocked[i] || extent <= 1 - REARM_MARGIN) armed[i] = true;
            } else if (armed[i]) {
                chosen = local.x > 0 ? box.positive() : box.negative();
                armed[i] = false;
                rearmBlocked[i] = true;
            }
            if (extent > 1 + REARM_MARGIN) rearmBlocked[i] = false;
        }
        return new Sample(false, chosen);
    }

    void reset() {
        previous = null;
        Arrays.fill(armed, false);
        Arrays.fill(rearmBlocked, false);
    }
}
