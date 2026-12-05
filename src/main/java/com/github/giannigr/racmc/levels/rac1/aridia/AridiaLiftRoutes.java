package com.github.giannigr.racmc.levels.rac1.aridia;

import com.github.giannigr.racmc.gameplay.movers.platform.NovalisPlatforms;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformRoute;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformRoute.Activation;
import java.util.List;

/** Unconditional class-651 factory lifts, using the original cylinder endpoints. */
public final class AridiaLiftRoutes {
    public static final List<PlatformRoute> ALL = List.of(
            lift(565, 144, 214.87899780273438, 25.50, 31.00, 24),
            lift(566, 172, 276, 5.50, 34.00, 100));

    private AridiaLiftRoutes() {}

    private static PlatformRoute lift(int row, double x, double y, double bottom, double top, int ticks) {
        // A 2-by-2 cap fits both shafts through the whole stroke; the broad visual rim clips the shaft corners.
        return new PlatformRoute(row, 651, 1, .10, ticks, 18, 8, Activation.BOARD_OR_CALL, true, 20,
                List.of(AridiaLevel.sourceToWorld(x, y, bottom), AridiaLevel.sourceToWorld(x, y, top)),
                PlatformRoute.ENDPOINT_TIMES);
    }

    public static PlatformRoute byPlacement(int placement) {
        return NovalisPlatforms.registeredRoute(AridiaLevel.KEY, placement);
    }
}
