package com.github.giannigr.racmc.gameplay.movers.platform;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import java.util.List;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** A translating deck's world-space path, normalized keyframe times and operation. */
public record PlatformRoute(int placement, int sourceClass, double halfWidth, double depth,
                            int travelTicks, int dwellTicks, int obstructedTicks, Activation activation,
                            boolean startsAtFarStop, int rampTicks, List<Vec3> stops, List<Double> times) {
    public enum Activation { CYCLIC, BOARD_OR_CALL }

    private static final List<Double> CRATER_TIMES = List.of(0d, .125, .25, .5, .75, 1d);
    public static final List<Double> ENDPOINT_TIMES = List.of(0d, 1d);
    public static final PlatformRoute CRATER = new PlatformRoute(1, 726, 1.375, .375, 80, 5, 10,
            Activation.BOARD_OR_CALL, false, 20, List.of(
            new Vec3(-.125, 65, -6.75),
            new Vec3(.125, 65.125, -9),
            new Vec3(.875, 63.25, -11.25),
            new Vec3(2.75, 58.75, -13.875),
            new Vec3(5.625, 54.5, -15.75),
            new Vec3(9.5, 50.75, -16.875)), CRATER_TIMES);

    // The original upper bank crosses the legacy slab. Retain the full top width and lower stop.
    private static final PlatformRoute ORIGINAL_CRATER = new PlatformRoute(1, 726, 1.375, .0625,
            CRATER.travelTicks, CRATER.dwellTicks, CRATER.obstructedTicks,
            CRATER.activation, CRATER.startsAtFarStop, CRATER.rampTicks, List.of(
            CRATER.stops.get(0).add(0, .25, 0), CRATER.stops.get(1).add(0, .25, 0),
            CRATER.stops.get(2), CRATER.stops.get(3), CRATER.stops.get(4), CRATER.stops.get(5)), CRATER.times);

    public static final List<PlatformRoute> ALL = List.of(CRATER,
            piston(714, 703, 1.3125, 41.75, 76.625, 12.25, -3.375, 15),
            piston(715, 703, 1.3125, 36.5625, 70.25, 11.8125, 3, 15),
            piston(727, 715, .6875, 70.5, 81.875, -4.9375, 1.5, 8),
            piston(728, 715, .6875, 86.8125, 84.875, -8.6875, 1.5, 8),
            piston(729, 715, .6875, 91.6875, 84.875, -31.5625, 3, 8),
            piston(730, 715, .6875, 94.125, 90.875, -29.8125, -3, 8),
            piston(731, 715, .6875, 94.375, 84.875, -16.8125, 1.5, 8));

    public PlatformRoute {
        stops = List.copyOf(stops);
        times = List.copyOf(times);
        if (stops.size() < 2 || stops.size() != times.size() || times.getFirst() != 0 || times.getLast() != 1
                || activation == null || travelTicks <= 0 || dwellTicks < 0 || obstructedTicks < 0 || rampTicks < 0) {
            throw new IllegalArgumentException("Invalid route at placement " + placement);
        }
        for (int i = 1; i < times.size(); i++) {
            if (!(times.get(i) > times.get(i - 1))) {
                throw new IllegalArgumentException("Invalid keyframe times at placement " + placement);
            }
        }
    }

    private static PlatformRoute piston(int placement, int sourceClass, double halfWidth,
                                        double x, double y, double z, double rise, int travelTicks) {
        // The narrow telescoping shaft extends into the original floor. Only the cap obstructs native bodies.
        return new PlatformRoute(placement, sourceClass, halfWidth, .25,
                travelTicks, 40, 4, Activation.CYCLIC, false, 0,
                List.of(new Vec3(x, y, z), new Vec3(x, y + rise, z)), ENDPOINT_TIMES);
    }

    public static @Nullable PlatformRoute byPlacement(int placement) {
        return NovalisPlatforms.registeredRoute(NovalisLevel.LEVEL, placement);
    }

    PlatformRoute forLevel(Level level) {
        return forTerrain(this == CRATER && LevelTriangleMeshes.get(level).isPresent());
    }

    PlatformRoute forTerrain(boolean original) {
        return original && this == CRATER ? ORIGINAL_CRATER : this;
    }

    boolean cyclic() {
        return activation == Activation.CYCLIC;
    }

    Vec3 stop(boolean far) {
        return far ? stops.getLast() : stops.getFirst();
    }

    Vec3 at(double progress) {
        for (int i = 1; i < times.size(); i++) {
            double end = times.get(i);
            if (progress < end) {
                double start = times.get(i - 1);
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
