package com.github.giannigr.racmc.rilgar;

import net.minecraft.world.phys.Vec3;

/** Feet positions on the native public city route, in the existing Rilgar dimension. */
public final class RilgarCity {
    public static final Vec3 LANDING = new Vec3(68.990005, 55.025001, 132.649998);
    public static final float LANDING_YAW = 178.900f;
    public static final Vec3 STATION_2_STAND = new Vec3(62.5, 54, 123.5);
    public static final Vec3 STATION_4_STAND = new Vec3(44.5, 83, 59.5);
    public static final Vec3 HOST_STAND = new Vec3(36.157410, 83, 46.679131);
    public static final float HOST_YAW = 0.992f;
    public static final Vec3 HOST_RESULT_STAND = new Vec3(36.1325, 83, 48.1775);

    private RilgarCity() {}

    public static boolean nearReturnMarker(Vec3 feet) {
        return feet.distanceToSqr(LANDING) <= 4;
    }
}
