package com.github.giannigr.racmc.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Common identity and coordinate mapping for the exterior level. */
public final class NovalisLevel {
    public static final ResourceKey<Level> LEVEL = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "novalis"));

    public static final double BLOCKS_PER_SOURCE_UNIT = 0.75;
    public static final Vec3 SOURCE_ORIGIN = new Vec3(162.530319, 136.393478, 60);
    public static final Vec3 WORLD_ORIGIN = new Vec3(0.5, 65, 0.5);

    private NovalisLevel() {}

    public static Vec3 sourceToWorld(double x, double y, double z) {
        return WORLD_ORIGIN.add(sourceToWorldDirection(x - SOURCE_ORIGIN.x, y - SOURCE_ORIGIN.y,
                z - SOURCE_ORIGIN.z).scale(BLOCKS_PER_SOURCE_UNIT));
    }

    /** Convert Z-up source directions, including normals, without translation or scaling. */
    public static Vec3 sourceToWorldDirection(double x, double y, double z) {
        return new Vec3(x, z, -y);
    }

    /** Source yaw rotates +X around +Z; Minecraft yaw rotates +Z toward -X. */
    public static float sourceToWorldYaw(double radians) {
        return (float) Mth.wrapDegrees(-90 - Math.toDegrees(radians));
    }
}
