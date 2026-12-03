package com.github.giannigr.racmc.aridia;

import com.github.giannigr.racmc.novalis.platform.PlatformRoute;
import java.util.List;

/** Unconditional class-651 factory lifts, using the original cylinder endpoints. */
public final class AridiaLiftRoutes {
    public static final List<PlatformRoute> ALL = List.of(
            lift(565, 144, 214.87899780273438, 25.50, 31.00, 24),
            lift(566, 172, 276, 5.50, 34.00, 100));

    private AridiaLiftRoutes() {}

    private static PlatformRoute lift(int row, double x, double y, double bottom, double top, int ticks) {
        // A 2-by-2 cap fits both shafts through the whole stroke; the broad visual rim clips the shaft corners.
        return new PlatformRoute(row, 651, 1, .10, ticks, 18, 8,
                List.of(AridiaLevel.sourceToWorld(x, y, bottom), AridiaLevel.sourceToWorld(x, y, top)));
    }

    public static PlatformRoute byPlacement(int placement) {
        for (var lift : ALL) {
            if (placement == lift.placement()) return lift;
        }
        return null;
    }
}
