package com.github.giannigr.racmc.gameplay.weapons.ryno;

import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.gameplay.weapons.RangedCrateHits;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Source lock scoring and ordered swept contacts in loaded, bounded Minecraft space. */
public final class RynoAim {
    public static final double PALM_SCALE = .70;
    public static final double DEFAULT_WORLD_SCALE = PALM_SCALE * .9375;
    static final double INITIAL_RANGE = 80;
    static final double FOLLOWUP_RANGE = 100;
    static final double INITIAL_CONE = 1.6981616;
    private static final double COLLISION_MARGIN = .12;

    record Launch(Vec3 muzzle, Vec3 bearing, HitResult obstruction) {}

    private RynoAim() {}

    /** Converted class-454 idle attachment centers. The vertex faces lie on the same Z plane. */
    public static Vec3 socket(int barrel) {
        return new Vec3(.615222 - .1394025 * (barrel / 3), .283376 - .139406 * (barrel % 3), .986015);
    }

    static Vec3 muzzle(ServerPlayer owner, int barrel) {
        Vec3 forward = owner.getLookAngle();
        Vec3 right = Vec3.directionFromRotation(0, owner.getYRot()).cross(new Vec3(0, 1, 0));
        Vec3 up = right.cross(forward);
        Vec3 socket = socket(barrel);
        double scale = owner.getScale();
        double side = owner.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
        return owner.getEyePosition().add(forward.scale((.10 + socket.z * DEFAULT_WORLD_SCALE) * scale))
                .add(right.scale((side * .33 + socket.y * DEFAULT_WORLD_SCALE) * scale))
                .add(up.scale((-.54 + socket.x * DEFAULT_WORLD_SCALE) * scale));
    }

    static @Nullable Launch launch(ServerPlayer owner, int barrel) {
        var level = owner.serverLevel();
        var muzzle = muzzle(owner, barrel);
        var eye = owner.getEyePosition();
        if (!loaded(level, eye, muzzle) || !level.isPositionEntityTicking(BlockPos.containing(muzzle))) return null;
        var forward = owner.getLookAngle();
        // Per-tick movement is three original counts: 3× source displacement is Minecraft's tick displacement.
        var motion = new Vec3(owner.getX() - owner.xo, owner.getY() - owner.yo, owner.getZ() - owner.zo);
        if (!RynoPayload.finite(motion, .65)) motion = Vec3.ZERO;
        var heading = forward.add(motion).normalize();
        if (heading.lengthSqr() < .9) heading = forward;
        var blocked = contact(level, owner, eye, muzzle, false);
        return new Launch(muzzle, heading, blocked.getType() == HitResult.Type.MISS ? null : blocked);
    }

    static boolean activeOwner(ServerPlayer owner, ServerLevel level) {
        return level.getServer().isSameThread() && owner.level() == level && owner.isAlive() && !owner.isRemoved() && !owner.isSpectator()
                && !owner.hasDisconnected() && level.getServer().getPlayerList().getPlayer(owner.getUUID()) == owner;
    }

    static boolean mayDamage(ServerPlayer owner, LivingEntity target) {
        if (target == owner || target.level() != owner.level() || !target.isAlive() || target.isRemoved()
                || !target.isPickable() || target.isInvulnerable() || target.isSpectator()
                || owner.isAlliedTo(target) || target.isAlliedTo(owner)
                || target instanceof TamableAnimal pet && owner.getUUID().equals(pet.getOwnerUUID())) return false;
        return !(target instanceof Player player) || owner.serverLevel().getServer().isPvpAllowed()
                && owner.canHarmPlayer(player) && !player.getAbilities().invulnerable;
    }

    static Vec3 aimPoint(LivingEntity target) { return target.getBoundingBox().getCenter(); }

    static boolean lockable(ServerPlayer owner, @Nullable LivingEntity target, Vec3 from, double range) {
        if (!(target instanceof Mob) || !mayDamage(owner, target) || target.isInvisibleTo(owner)
                || owner.serverLevel().getEntity(target.getUUID()) != target) return false;
        Vec3 aim = aimPoint(target);
        return aim.subtract(from).horizontalDistanceSqr() < range * range
                && visible(owner.level(), owner, from, aim);
    }

    static @Nullable LivingEntity search(ServerPlayer owner, Vec3 from, boolean followup, Set<UUID> past) {
        double range = followup ? FOLLOWUP_RANGE : INITIAL_RANGE;
        double cone = followup ? Math.PI : INITIAL_CONE;
        Vec3 facing = owner.getLookAngle();
        var area = new AABB(from, from).inflate(range);
        double best = Double.POSITIVE_INFINITY;
        LivingEntity chosen = null;
        for (var candidate : owner.serverLevel().getEntitiesOfClass(Mob.class, area,
                mob -> !past.contains(mob.getUUID()) && mayDamage(owner, mob) && !mob.isInvisibleTo(owner))) {
            double score = score(aimPoint(candidate).subtract(from), facing, range, cone);
            if (!Double.isFinite(score) || score > best
                    || score == best && chosen != null && candidate.getId() >= chosen.getId()
                    || !lockable(owner, candidate, from, range)) continue;
            best = score;
            chosen = candidate;
        }
        return chosen;
    }

    static double score(Vec3 offset, Vec3 facing, double range, double cone) {
        double distance = offset.horizontalDistance();
        double yaw = RynoBallistics.wrap(RynoBallistics.yaw(offset) - RynoBallistics.yaw(facing));
        double pitch = RynoBallistics.wrap(RynoBallistics.pitch(offset) - RynoBallistics.pitch(facing));
        if (distance >= range || Math.abs(yaw) >= cone || Math.abs(pitch) >= cone) return Double.POSITIVE_INFINITY;
        return distance <= 5 ? distance / 5 : distance * (1 + yaw * yaw * pitch * pitch);
    }

    static boolean loaded(Level level, Vec3 from, Vec3 to) {
        if (!RynoPayload.finite(from, 30_000_000) || !RynoPayload.finite(to, 30_000_000)) return false;
        var a = BlockPos.containing(from);
        var b = BlockPos.containing(to);
        return !level.isOutsideBuildHeight(a) && !level.isOutsideBuildHeight(b)
                && level.getWorldBorder().isWithinBounds(a) && level.getWorldBorder().isWithinBounds(b)
                && level.hasChunksAt(a, b);
    }

    /** Shared with the client launch join; covers all solid shapes and falling RaC crates. */
    public static boolean visible(Level level, Entity context, Vec3 from, Vec3 to) {
        return loaded(level, from, to) && contact(level, context, from, to, false).getType() == HitResult.Type.MISS;
    }

    static HitResult terrain(Level level, Entity context, Vec3 from, Vec3 to) {
        return TriangleRays.clip(level, new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, context));
    }

    static HitResult contact(Level level, Entity context, Vec3 from, Vec3 to, boolean living) {
        HitResult wall = terrain(level, context, from, to);
        boolean solid = wall.getType() == HitResult.Type.BLOCK;
        Vec3 limit = solid ? wall.getLocation() : to;
        double nearest = solid ? limit.distanceToSqr(from) : Double.POSITIVE_INFINITY;
        EntityHitResult first = null;
        for (var entity : level.getEntities(context, new AABB(from, limit).inflate(COLLISION_MARGIN), candidate ->
                candidate instanceof FallingBlockEntity crate && RangedCrateHits.eligible(crate.getBlockState())
                        || living && context instanceof RynoMissile missile && candidate instanceof LivingEntity target
                        && missile.mayStrike(target))) {
            var box = entity.getBoundingBox();
            Vec3 entry = box.contains(from) ? from : box.clip(from, limit).orElse(null);
            if (entry == null) continue;
            double distance = entry.distanceToSqr(from);
            if (distance < nearest || distance == nearest && first != null && entity.getId() < first.getEntity().getId()) {
                nearest = distance;
                first = new EntityHitResult(entity, entry);
            }
        }
        return first == null ? wall : first;
    }
}
