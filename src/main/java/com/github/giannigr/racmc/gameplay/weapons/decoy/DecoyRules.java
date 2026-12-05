package com.github.giannigr.racmc.gameplay.weapons.decoy;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class DecoyRules {
    static final int CAP = 6;
    static final int CAST_LOCK = 7; // original 20/60 s
    static final int WALL_TICKS = 10;
    static final int DEFLATE_TICKS = 20;
    static final int FLIGHT_LIMIT = 80;
    static final int SAFETY_LIFETIME = 20 * 60 * 3;
    static final double GRAVITY = 9.0 / (20 * 20);
    public static final double LURE_RADIUS = 12;

    private DecoyRules() {}

    static Vec3 launch(float yaw, float pitch) {
        // Camera-directed 3.5-unit short throw. Fit the horizontal and vertical steps at 20 Hz.
        double forward = 3.5 / 20;
        double slope = Math.tan(Math.toRadians(-Mth.clamp(pitch, -34, 80)));
        double lift = Math.clamp(forward * slope + GRAVITY * 10, -.45, GRAVITY * 10);
        return Vec3.directionFromRotation(0, yaw).scale(forward).add(0, lift, 0);
    }

    static Vec3 bounce(Vec3 speed, boolean x, boolean y, boolean z) {
        return new Vec3(speed.x * (x ? -.2 : .2), speed.y * (y ? -.2 : .2), speed.z * (z ? -.2 : .2));
    }

    static boolean responder(EntityType<?> type) {
        // These native hostile melee goals can use a living target without blasts, projectiles,
        // block changes, or AI Brain memories that this adapter would have to own.
        return type == EntityType.ZOMBIE || type == EntityType.HUSK || type == EntityType.ZOMBIE_VILLAGER
                || type == EntityType.SPIDER || type == EntityType.CAVE_SPIDER
                || type == EntityType.SILVERFISH || type == EntityType.ENDERMITE;
    }

    public static boolean canLure(ServerLevel level, ServerPlayer owner, LivingEntity lure, Mob mob) {
        return responder(mob.getType()) && mob.isAlive() && !mob.isNoAi() && !mob.isAlliedTo(lure)
                && !mob.isAlliedTo(owner) && mob.canAttackType(lure.getType()) && mob.canAttack(lure)
                && mob.isWithinRestriction(lure.blockPosition()) && lure.distanceToSqr(mob) < LURE_RADIUS * LURE_RADIUS
                && loaded(level, new AABB(mob.getEyePosition(), lure.getEyePosition()))
                && mob.getSensing().hasLineOfSight(lure);
    }

    public static boolean loaded(ServerLevel world, AABB bounds) {
        var min = BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ);
        var max = BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ);
        return !world.isOutsideBuildHeight(min) && !world.isOutsideBuildHeight(max)
                && world.getWorldBorder().isWithinBounds(min) && world.getWorldBorder().isWithinBounds(max)
                && world.hasChunksAt(min, max);
    }
}
