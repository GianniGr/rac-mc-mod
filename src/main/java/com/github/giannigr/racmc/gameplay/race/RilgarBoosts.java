package com.github.giannigr.racmc.gameplay.race;

import java.util.List;
import net.minecraft.world.phys.Vec3;

/** L05 groups 26/27, fitted in the shared native coordinate frame. */
final class RilgarBoosts {
    private static final int RIDER_TICKS = 60; // Common server timing; the raw retail field differs by video rate.
    private static final int RIVAL_TICKS = 40;
    private static final int COOLDOWN_TICKS = 20;

    // Converted placement anchors rounded to 1/8 block, with native yaw. The source's pitch and
    // roll are adapted to the local block terrain. No fitted route geometry or art is loaded here.
    static final List<RacePickup> PICKUPS = List.of(
            hoop(22.5, 63.375, -117, 76.1f), hoop(21.75, 77.75, -33.25, -147.5f),
            hoop(-103.25, 68.25, 15.75, -65.8f), hoop(-128.5, 65.625, -34.75, 18.6f),
            hoop(-78.5, 68.25, -130.75, 96.8f), hoop(-31.875, 64.875, -99.375, 84.8f),
            hoop(-52, 65.125, -110.5, 136.1f),
            pad(-113.125, 59, 1.5, 121), pad(-103.375, 59, 10.25, 121),
            pad(-110, 65, -102.25, -162.7f), pad(61.125, 64, -80.375, 70.5f),
            pad(76.125, 63.625, -93.75, 14.4f), pad(-11.875, 65.125, 21.375, 30.5f),
            pad(-40.375, 65.125, 43.75, 112), pad(-116.625, 65.125, -66.375, -160.9f),
            pad(-32.875, 59.125, -104.375, -90), pad(35.125, 55.375, -116, -105.3f),
            pad(-4.625, 58.375, -114.75, -105.4f), pad(-135.75, 59.125, -39, -162.7f),
            pad(-118.5, 59.125, -80.875, -162.7f), pad(3.375, 64.75, -10.5, 30.7f),
            pad(-85.625, 59.125, 17.125, 121));

    private RilgarBoosts() {}

    private static RacePickup hoop(double x, double y, double z, float yaw) {
        return pickup(x, y, z, yaw, new Vec3(2.9, 2.9, .5), new Vec3(2.5, 2.5, .5), false);
    }

    private static RacePickup pad(double x, double y, double z, float yaw) {
        return pickup(x, y, z, yaw, new Vec3(1.25, 1.5, 2.8), new Vec3(1.4, .5, 2.8), true);
    }

    private static RacePickup pickup(double x, double y, double z, float yaw, Vec3 player, Vec3 rival, boolean pad) {
        return new RacePickup(new Vec3(x, y, z), yaw, player.scale(.75), rival.scale(.75), pad,
                RIDER_TICKS, RIVAL_TICKS, COOLDOWN_TICKS);
    }
}
