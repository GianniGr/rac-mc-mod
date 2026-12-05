package com.github.giannigr.racmc.levels.rac1.rilgar;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CollisionProfile;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Shared L05 race-district transform for native authoring and the client art scene. */
public final class RilgarCourseTransform {
    public static final double BLOCKS_PER_SOURCE_UNIT = 0.75;
    private static final Vec3 SOURCE_ORIGIN = new Vec3(247, 287, 76);
    private static final Vec3 WORLD_ORIGIN = new Vec3(0.5, 65, 0.5);
    public static final Rac1CollisionProfile.Transform COLLISION_TRANSFORM =
            new Rac1CollisionProfile.Transform(SOURCE_ORIGIN, WORLD_ORIGIN, BLOCKS_PER_SOURCE_UNIT, 0);

    private RilgarCourseTransform() {}

    public static Vec3 sourceToWorld(double x, double y, double z) {
        return WORLD_ORIGIN.add(sourceToWorldDirection(x - SOURCE_ORIGIN.x, y - SOURCE_ORIGIN.y,
                z - SOURCE_ORIGIN.z).scale(BLOCKS_PER_SOURCE_UNIT));
    }

    public static Vec3 sourceToWorldDirection(double x, double y, double z) {
        return new Vec3(x, z, -y);
    }

    public static float sourceToWorldYaw(double radians) {
        return (float) Mth.wrapDegrees(-90 - Math.toDegrees(radians));
    }
}
