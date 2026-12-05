package com.github.giannigr.racmc.levels.rac1.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.Rac1CoordinateTransform;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CollisionProfile;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Common identity and world placement for the Novalis room scene and its test route. */
public final class NovalisGoldRoom {
    public static final ResourceKey<Level> LEVEL = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "novalis_gold_room"));

    public static final Vec3 PAD_POSITION = new Vec3(8.5, 65.0, 8.5);
    public static final float PAD_YAW = sourceToWorldYaw(1.838649);
    private static final double SOURCE_PAD_X = 253.863800;
    private static final double SOURCE_PAD_Y = 128.129501;
    private static final double SOURCE_PAD_Z = 54.468517;
    private static final Rac1CoordinateTransform AXES = new Rac1CoordinateTransform(0.5f);
    public static final Rac1CollisionProfile.Transform COLLISION_TRANSFORM = new Rac1CollisionProfile.Transform(
            new Vec3(SOURCE_PAD_X, SOURCE_PAD_Y, SOURCE_PAD_Z), PAD_POSITION, 0.5, 0);

    private NovalisGoldRoom() {}

    public static boolean original(Level level) {
        return LEVEL.equals(level.dimension()) && LevelTriangleMeshes.get(level).isPresent();
    }

    public static Vec3 sourceToWorld(double x, double y, double z) {
        float[] offset = AXES.convert((float) (x - SOURCE_PAD_X), (float) (y - SOURCE_PAD_Y),
                (float) (z - SOURCE_PAD_Z));
        return PAD_POSITION.add(offset[0], offset[1], offset[2]);
    }

    public static Vec3 sourceToWorldDirection(float x, float y, float z) {
        float[] direction = AXES.convertDirection(x, y, z);
        return new Vec3(direction[0], direction[1], direction[2]);
    }

    /** Source yaw rotates +X around +Z; Minecraft yaw rotates +Z toward -X. */
    public static float sourceToWorldYaw(double radians) {
        return (float) Math.toDegrees(Math.atan2(-Math.cos(radians), -Math.sin(radians)));
    }
}
