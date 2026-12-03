package com.github.giannigr.racmc.novalis.platform;

import com.github.giannigr.racmc.aridia.AridiaLevel;
import com.github.giannigr.racmc.aridia.AridiaLiftRoutes;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Level 01 placement identities and hand-fit Minecraft paths. Coordinates denote deck top centers. */
public record PlatformRoute(int placement, int sourceClass, double halfWidth, double depth,
                            int travelTicks, int dwellTicks, int obstructedTicks, List<Vec3> stops) {
    private static final double[] CRATER_TIMES = {0, .125, .25, .5, .75, 1};
    public static final PlatformRoute CRATER = new PlatformRoute(1, 726, 1.375, .375, 80, 5, 10, List.of(
            new Vec3(-.125, 65, -6.75),
            new Vec3(.125, 65.125, -9),
            new Vec3(.875, 63.25, -11.25),
            new Vec3(2.75, 58.75, -13.875),
            new Vec3(5.625, 54.5, -15.75),
            new Vec3(9.5, 50.75, -16.875)));

    // The original upper bank crosses the legacy slab. Retain the full top width and lower stop.
    private static final PlatformRoute ORIGINAL_CRATER = new PlatformRoute(1, 726, 1.375, .0625, 80, 5, 10, List.of(
            CRATER.stops.get(0).add(0, .25, 0), CRATER.stops.get(1).add(0, .25, 0),
            CRATER.stops.get(2), CRATER.stops.get(3), CRATER.stops.get(4), CRATER.stops.get(5)));

    public static final List<PlatformRoute> ALL = List.of(CRATER,
            piston(714, 703, 41.75, 76.625, 12.25, -3.375, 15),
            piston(715, 703, 36.5625, 70.25, 11.8125, 3, 15),
            piston(727, 715, 70.5, 81.875, -4.9375, 1.5, 8),
            piston(728, 715, 86.8125, 84.875, -8.6875, 1.5, 8),
            piston(729, 715, 91.6875, 84.875, -31.5625, 3, 8),
            piston(730, 715, 94.125, 90.875, -29.8125, -3, 8),
            piston(731, 715, 94.375, 84.875, -16.8125, 1.5, 8));

    public PlatformRoute {
        stops = List.copyOf(stops);
    }

    private static PlatformRoute piston(int placement, int sourceClass, double x, double y, double z,
                                        double rise, int travelTicks) {
        // The narrow telescoping shaft extends into the original floor. Only the cap obstructs native bodies.
        return new PlatformRoute(placement, sourceClass, sourceClass == 703 ? 1.3125 : .6875, .25,
                travelTicks, 40, 4, List.of(new Vec3(x, y, z), new Vec3(x, y + rise, z)));
    }

    public static @Nullable PlatformRoute byPlacement(int placement) {
        for (var route : ALL) {
            if (route.placement == placement) return route;
        }
        return null;
    }

    static @Nullable PlatformRoute byPlacement(Level level, int placement) {
        return AridiaLevel.KEY.equals(level.dimension()) ? AridiaLiftRoutes.byPlacement(placement)
                : byPlacement(placement);
    }

    PlatformRoute forLevel(Level level) {
        return forTerrain(this == CRATER && LevelTriangleMeshes.get(level).isPresent());
    }

    PlatformRoute forTerrain(boolean original) {
        return original && this == CRATER ? ORIGINAL_CRATER : this;
    }

    boolean cyclic() {
        return sourceClass != 726 && sourceClass != 651;
    }

    boolean startsAtFarStop() {
        return sourceClass == 651;
    }

    Vec3 stop(boolean far) {
        return far ? stops.getLast() : stops.getFirst();
    }

    Vec3 at(double progress) {
        if (stops.size() == 2) return stops.getFirst().lerp(stops.getLast(), progress);
        // The cliff lift leaves the lip nearly level, then turns into the diagonal descent.
        for (int i = 1; i < CRATER_TIMES.length; i++) {
            double end = CRATER_TIMES[i];
            if (progress < end) {
                double start = CRATER_TIMES[i - 1];
                return stops.get(i - 1).lerp(stops.get(i), (progress - start) / (end - start));
            }
        }
        return stop(true);
    }

    public AABB deck(Vec3 top) {
        return new AABB(top.x - halfWidth, top.y - depth, top.z - halfWidth,
                top.x + halfWidth, top.y, top.z + halfWidth);
    }
}
