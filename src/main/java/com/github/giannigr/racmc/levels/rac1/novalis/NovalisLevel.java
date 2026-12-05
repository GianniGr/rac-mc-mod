package com.github.giannigr.racmc.levels.rac1.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CollisionProfile;
import java.util.Set;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Common identity and coordinate mapping for the exterior level. */
public final class NovalisLevel {
    public static final int SOURCE_LEVEL_ID = 1;
    public static final ResourceKey<Level> LEVEL = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "novalis"));

    public static final double BLOCKS_PER_SOURCE_UNIT = 0.75;
    public static final Vec3 SOURCE_ORIGIN = new Vec3(162.530319, 136.393478, 60);
    public static final Vec3 WORLD_ORIGIN = new Vec3(0.5, 65, 0.5);
    private static final Rac1CollisionProfile.Transform TRANSFORM =
            new Rac1CollisionProfile.Transform(SOURCE_ORIGIN, WORLD_ORIGIN, BLOCKS_PER_SOURCE_UNIT, 0);

    /** The observed non-water L01 surfaces, including special traversal material IDs. */
    public static final Rac1CollisionProfile EXTERIOR_COLLISION =
            new Rac1CollisionProfile(TRANSFORM, Set.of(4, 8, 9, 10, 12, 31), false);

    private NovalisLevel() {}

    public static Vec3 sourceToWorld(double x, double y, double z) {
        return TRANSFORM.sourceToWorld(x, y, z);
    }

    /** Convert Z-up source directions, including normals, without translation or scaling. */
    public static Vec3 sourceToWorldDirection(double x, double y, double z) {
        return TRANSFORM.sourceToWorldDirection(x, y, z);
    }

    /** Source yaw rotates +X around +Z; Minecraft yaw rotates +Z toward -X. */
    public static float sourceToWorldYaw(double radians) {
        return (float) Mth.wrapDegrees(-90 - Math.toDegrees(radians));
    }
}
