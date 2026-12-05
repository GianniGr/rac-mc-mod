package com.github.giannigr.racmc.gameplay.weapons.doom;

import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Source behavior and the Minecraft contact/owner policy. No media or client authority. */
public final class DoomRules {
    public static final int WINDUP = 6;
    public static final int COOLDOWN = 7; // ceil(20/3) retail ticks
    public static final int USE_DURATION = 72_000;
    public static final int AGENTS = 4;
    public static final int OWNER_AGENT_CAP = 8;
    static final int LEVEL_AGENT_CAP = 64;
    static final int OWNER_CANISTER_CAP = 2;
    static final int LEVEL_CANISTER_CAP = 16;
    static final int CANISTER_LIFE = 200;
    static final int AGENT_LIFE = 1_200;
    static final int SEARCH_INTERVAL = 5;
    static final double SEARCH_RANGE = 40;
    static final double OWNER_LEASH = 48;
    static final double BLAST_RADIUS = 1;
    static final float BLAST_DAMAGE = 22.5f; // retail 3, using the existing 5 × 1.5 arsenal conversion
    public static final double GRAVITY = 9.0 / 400;
    public static final float CANISTER_WIDTH = .28f;

    private DoomRules() {}

    public static Vec3 palmRoot(Vec3 feet, double eyeHeight) {
        return feet.add(0, Math.max(.25, eyeHeight - .38), 0);
    }

    public static Vec3 palm(Vec3 feet, double eyeHeight, float yaw, HumanoidArm side) {
        var forward = Vec3.directionFromRotation(0, yaw);
        var right = new Vec3(-forward.z, 0, forward.x);
        return palmRoot(feet, eyeHeight).add(forward.scale(.64))
                .add(right.scale(side == HumanoidArm.RIGHT ? .33 : -.33));
    }

    public static Vec3 launch(float yaw, float pitch) {
        // Native look replaces the original L1/L2 camera solver; keep its base aimed reach and gravity.
        double angle = Math.toRadians(Math.clamp(pitch, -80, 34));
        return Vec3.directionFromRotation(0, yaw).scale(Math.sqrt(GRAVITY * 3.5 / 2))
                .add(0, Math.clamp(.19 - .25 * Math.sin(angle), .03, .41), 0);
    }

    static boolean active(ServerPlayer owner, ServerLevel level) {
        return owner.isAlive() && !owner.isRemoved() && !owner.isSpectator() && !owner.hasDisconnected()
                && owner.level() == level && level.getServer().getPlayerList().getPlayer(owner.getUUID()) == owner;
    }

    static boolean withinLeash(Vec3 first, Vec3 second) {
        return first.distanceToSqr(second) <= OWNER_LEASH * OWNER_LEASH;
    }

    static boolean loaded(ServerLevel level, AABB area) {
        var lo = BlockPos.containing(area.minX, area.minY, area.minZ);
        var hi = BlockPos.containing(area.maxX, area.maxY, area.maxZ);
        return !level.isOutsideBuildHeight(lo) && !level.isOutsideBuildHeight(hi)
                && level.getWorldBorder().isWithinBounds(lo) && level.getWorldBorder().isWithinBounds(hi)
                && level.hasChunksAt(lo, hi);
    }

    static boolean mayDamage(ServerPlayer owner, LivingEntity target) {
        if (target == owner || target instanceof DoomBot || !target.isAlive() || target.isRemoved()
                || target.isSpectator() || target.isInvulnerable() || target.level() != owner.level()) return false;
        if (target instanceof OwnableEntity pet && (owner.getUUID().equals(pet.getOwnerUUID())
                || pet.getOwner() instanceof Player keeper && (owner.isAlliedTo(keeper) || keeper.isAlliedTo(owner))))
            return false;
        if (target instanceof Player player)
            return !player.getAbilities().invulnerable && owner.getServer().isPvpAllowed() && owner.canHarmPlayer(player);
        return !owner.isAlliedTo(target) && !target.isAlliedTo(owner);
    }

    static boolean huntable(ServerPlayer owner, LivingEntity target) {
        return target instanceof Enemy && mayDamage(owner, target) && !target.isInvisibleTo(owner);
    }

    static boolean visible(ServerLevel level, Entity viewer, Vec3 from, Vec3 to, @Nullable BlockPos allow) {
        if (!loaded(level, new AABB(from, to))) return false;
        var trace = TriangleRays.clip(level, new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, viewer));
        return TriangleRays.misses(trace) || TriangleRays.hitsBlock(trace, allow);
    }

    static Vec3 nearest(AABB box, Vec3 point) {
        return new Vec3(Math.clamp(point.x, box.minX, box.maxX), Math.clamp(point.y, box.minY, box.maxY),
                Math.clamp(point.z, box.minZ, box.maxZ));
    }

    static boolean withinBlast(Vec3 origin, AABB bounds) {
        return withinBlast(origin, bounds, BLAST_RADIUS);
    }

    static boolean withinBlast(Vec3 origin, AABB bounds, double radius) {
        return nearest(bounds, origin).distanceToSqr(origin) <= radius * radius;
    }

    static boolean crossesContact(Vec3 from, Vec3 to, AABB target, double margin) {
        var expanded = target.inflate(margin);
        return expanded.contains(from) || expanded.contains(to) || expanded.clip(from, to).isPresent();
    }

    static boolean expired(long now, long admitted, int lifetime) {
        return now < admitted || now - admitted >= lifetime;
    }

    static long nextAgentAt(long opened, int agentsAlreadyReleased) {
        // Carry the 60-Hz remainder: relative edges are 3, 6, 8, 11 ticks.
        return opened + (8L * (agentsAlreadyReleased + 1) + 2) / 3;
    }

    static boolean belowCap(int owner, int level, boolean agent) {
        return agent ? owner < OWNER_AGENT_CAP && level < LEVEL_AGENT_CAP
                : owner < OWNER_CANISTER_CAP && level < LEVEL_CANISTER_CAP;
    }
}
