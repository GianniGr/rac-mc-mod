package com.github.giannigr.racmc.gameplay.weapons.suckcannon;

import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.gameplay.weapons.RangedCrateHits;
import java.util.Comparator;
import java.util.function.Predicate;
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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

final class SuckCannonAim {
    static final double PULL_RANGE = 15;
    static final double VORTEX_RANGE = 17;

    record Mouth(Vec3 eye, Vec3 point, Vec3 forward, Vec3 end) {}

    private SuckCannonAim() {}

    static Mouth mouth(ServerPlayer owner) {
        Vec3 eye = owner.getEyePosition();
        Vec3 look = owner.getLookAngle();
        Vec3 side = Vec3.directionFromRotation(0, owner.getYRot()).cross(new Vec3(0, 1, 0));
        if (owner.getMainArm() == HumanoidArm.LEFT) side = side.scale(-1);
        Vec3 muzzle = eye.add(look.scale(.74)).add(side.scale(.27)).add(0, -.30, 0);
        if (!clear(owner.serverLevel(), owner, eye, muzzle)) return null;
        // The visual scan stops at an unloaded edge even when a nearer capture would be legal.
        Vec3 end = muzzle;
        for (int step = 1; step <= VORTEX_RANGE; step++) {
            Vec3 next = muzzle.add(look.scale(step));
            if (!clear(owner.serverLevel(), owner, end, next)) break;
            end = next;
        }
        return new Mouth(eye, muzzle, look, end);
    }

    static Mob choose(ServerPlayer owner, Mouth mouth, Predicate<Mob> available) {
        var area = new AABB(mouth.point(), mouth.point()).inflate(PULL_RANGE);
        return owner.serverLevel().getEntitiesOfClass(Mob.class, area,
                        target -> available.test(target) && captureCandidate(owner, mouth, target, true)).stream()
                .min(Comparator.<Mob>comparingDouble(mob -> center(mob).distanceToSqr(mouth.point()))
                        .thenComparingInt(Entity::getId)).orElse(null);
    }

    static boolean captureCandidate(ServerPlayer owner, Mouth mouth, Mob target, boolean acquire) {
        if (!canDamage(owner, target) || target instanceof TamableAnimal || target.hasCustomName()
                || target.isVehicle() || target.isPassenger() || target.isLeashed()
                || SuckCannonMagazine.Creature.snapshot(target).isEmpty()) return false;
        var point = center(target);
        var fromMouth = point.subtract(mouth.point());
        var level = owner.serverLevel();
        return fromMouth.lengthSqr() < PULL_RANGE * PULL_RANGE
                && (!acquire || inPullCone(mouth.forward(), fromMouth))
                && level.mayInteract(owner, target.blockPosition())
                && clear(level, owner, mouth.eye(), point) && clear(level, owner, mouth.point(), point);
    }

    static boolean inPullCone(Vec3 look, Vec3 offset) {
        double angle = offset.lengthSqr() < 9 ? 110 : 12;
        return offset.lengthSqr() < 1e-8 || look.dot(offset.normalize()) > Math.cos(Math.toRadians(angle));
    }

    static LivingEntity homingTarget(ServerPlayer owner, Mouth mouth) {
        Vec3 start = mouth.point();
        Vec3 viewEnd = mouth.eye().add(mouth.forward().scale(50));
        var direct = owner.serverLevel().getEntitiesOfClass(LivingEntity.class, new AABB(mouth.eye(), viewEnd).inflate(.1),
                        target -> canDamage(owner, target)
                                && target.getBoundingBox().clip(mouth.eye(), viewEnd).isPresent()
                                && clear(owner.serverLevel(), owner, mouth.eye(), center(target))
                                && clear(owner.serverLevel(), owner, start, center(target))).stream()
                .min(Comparator.<LivingEntity>comparingDouble(target -> center(target).distanceToSqr(mouth.eye()))
                        .thenComparingInt(Entity::getId)).orElse(null);
        if (direct != null) return direct;

        Vec3 end = start.add(mouth.forward().scale(24));
        return owner.serverLevel().getEntitiesOfClass(LivingEntity.class, new AABB(start, end).inflate(4),
                        target -> {
                            if (!canDamage(owner, target) || target instanceof Player) return false;
                            Vec3 point = center(target), offset = point.subtract(start);
                            double angle = offset.lengthSqr() < 6.25 ? 60 : 26;
                            return offset.lengthSqr() < 24 * 24
                                    && offset.normalize().dot(mouth.forward()) >= Math.cos(Math.toRadians(angle))
                                    && clear(owner.serverLevel(), owner, mouth.eye(), point)
                                    && clear(owner.serverLevel(), owner, start, point);
                        }).stream().min(Comparator.<LivingEntity>comparingDouble(target -> center(target).distanceToSqr(start))
                        .thenComparingInt(Entity::getId)).orElse(null);
    }

    static boolean canDamage(ServerPlayer owner, LivingEntity target) {
        if (target == owner || target.level() != owner.level() || !target.isAlive() || target.isRemoved()
                || !target.isPickable() || target.isInvulnerable() || target.isSpectator()
                || target.isInvisibleTo(owner) || owner.isAlliedTo(target) || target.isAlliedTo(owner)
                || target instanceof TamableAnimal pet && owner.getUUID().equals(pet.getOwnerUUID())) return false;
        if (target instanceof Player player) {
            return owner.serverLevel().getServer().isPvpAllowed() && owner.canHarmPlayer(player)
                    && !player.getAbilities().invulnerable;
        }
        return target instanceof Mob;
    }

    static Vec3 center(Entity entity) { return entity.getBoundingBox().getCenter(); }

    static boolean clear(ServerLevel level, Entity context, Vec3 from, Vec3 to) {
        var wall = clip(level, context, from, to);
        if (wall == null || wall.getType() != HitResult.Type.MISS) return false;
        for (var crate : level.getEntitiesOfClass(FallingBlockEntity.class, new AABB(from, to).inflate(.01),
                SuckCannonAim::crate)) {
            var bounds = crate.getBoundingBox();
            if (bounds.contains(from) || bounds.contains(to) || bounds.clip(from, to).isPresent()) return false;
        }
        return true;
    }

    static boolean crate(FallingBlockEntity falling) {
        return !falling.isRemoved() && RangedCrateHits.eligible(falling.getBlockState());
    }

    static HitResult clip(ServerLevel level, Entity context, Vec3 from, Vec3 to) {
        if (!finite(from) || !finite(to)) return null;
        BlockPos first = BlockPos.containing(from), last = BlockPos.containing(to);
        if (level.isOutsideBuildHeight(first) || level.isOutsideBuildHeight(last)
                || !level.getWorldBorder().isWithinBounds(first) || !level.getWorldBorder().isWithinBounds(last)
                || !level.hasChunksAt(first, last)) return null;
        return TriangleRays.clip(level, new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, context));
    }

    static boolean finite(Vec3 vector) {
        return Double.isFinite(vector.x) && Double.isFinite(vector.y) && Double.isFinite(vector.z);
    }
}
