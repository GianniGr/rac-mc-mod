package com.github.giannigr.racmc.gameplay.weapons.devastator;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import java.util.Comparator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

final class DevastatorFlight {
    static final int LIFE_TICKS = 100;
    static final int STRAIGHT_TICKS = 2;
    static final double RANGE = 70;
    static final double INITIAL_SPEED = 1.0 / 3.0;
    private static final double ACCELERATION = 1 - .9 * .9 * .9;
    private static final double TURN = Math.toRadians(18);
    private static final double LOCK_COS = Math.cos(Math.toRadians(10));
    private static final double GOLD_LOCK_COS = Math.cos(Math.toRadians(50));
    private static final double RETARGET_RANGE = 40;
    private static final double HALF_WIDTH = .12;

    record Launch(Vec3 muzzle, Vec3 heading, @Nullable LivingEntity target) {}
    private record Aim(LivingEntity target, Vec3 point, boolean onCrosshair, double distance) {}

    private DevastatorFlight() {}

    static @Nullable Launch prepare(ServerLevel level, ServerPlayer shooter, boolean gold) {
        Vec3 eyes = shooter.getEyePosition();
        Vec3 muzzle = muzzle(shooter);
        if (!clearMuzzle(level, shooter, eyes, muzzle)) return null;

        Vec3 look = shooter.getLookAngle();
        Vec3 eyeEnd = sightEnd(level, shooter, eyes, look);
        var aim = acquire(level, shooter, eyes, muzzle, look, eyeEnd, gold ? GOLD_LOCK_COS : LOCK_COS);
        Vec3 convergence = aim != null && aim.onCrosshair() ? aim.point() : eyeEnd;
        Vec3 heading = convergence.subtract(muzzle).normalize();
        if (heading.dot(look) <= 0) heading = look;
        return new Launch(muzzle, heading, aim == null ? null : aim.target());
    }

    static Vec3 muzzle(ServerPlayer shooter) {
        double yaw = Math.toRadians(shooter.getYRot());
        double side = shooter.getMainArm() == HumanoidArm.RIGHT ? .26 : -.26;
        return shooter.getEyePosition().add(shooter.getLookAngle().scale(.55))
                .add(-Math.cos(yaw) * side, -.22, -Math.sin(yaw) * side);
    }

    static boolean clearMuzzle(ServerLevel level, Entity shooter, Vec3 root, Vec3 muzzle) {
        var bounds = new AABB(root, muzzle).inflate(HALF_WIDTH, 0, HALF_WIDTH)
                .expandTowards(0, 2 * HALF_WIDTH, 0);
        if (!loaded(level, bounds)) return false;
        for (var shape : level.getBlockCollisions(shooter, bounds)) {
            for (AABB box : shape.toAabbs()) {
                var expanded = box.inflate(HALF_WIDTH, 0, HALF_WIDTH).expandTowards(0, -2 * HALF_WIDTH, 0);
                if (expanded.contains(root) || expanded.contains(muzzle) || expanded.clip(root, muzzle).isPresent())
                    return false;
            }
        }
        return LevelTriangleMeshes.get(level).flatMap(mesh -> mesh.clip(root, muzzle)).isEmpty();
    }

    // Clip only loaded segments; a distant missing chunk must not disable closer aim or be loaded by it.
    private static Vec3 sightEnd(ServerLevel level, ServerPlayer shooter, Vec3 eyes, Vec3 look) {
        Vec3 from = eyes;
        for (int distance = 8; ; distance += 8) {
            Vec3 to = eyes.add(look.scale(Math.min(distance, RANGE)));
            if (!loaded(level, new AABB(from, to))) return from;
            var hit = clip(level, shooter, from, to);
            if (hit.getType() != HitResult.Type.MISS) return hit.getLocation();
            if (distance >= RANGE) return to;
            from = to;
        }
    }

    private static @Nullable Aim acquire(ServerLevel level, ServerPlayer shooter, Vec3 eyes, Vec3 muzzle,
                                         Vec3 look, Vec3 eyeEnd, double lockCos) {
        var area = new AABB(eyes, eyeEnd).inflate(RANGE * Math.sqrt(1 - lockCos * lockCos));
        var candidates = level.getEntitiesOfClass(LivingEntity.class, area,
                target -> target instanceof Enemy && mayDamage(shooter, target));
        return candidates.stream()
                .map(target -> aim(target, eyes, look, eyeEnd, lockCos))
                .filter(aim -> aim != null
                        && visible(level, shooter, eyes, aim.point())
                        && visible(level, shooter, muzzle, aim.point()))
                .min(Comparator.<Aim, Boolean>comparing(Aim::onCrosshair).reversed()
                        .thenComparingDouble(Aim::distance).thenComparingInt(aim -> aim.target().getId()))
                .orElse(null);
    }

    private static @Nullable Aim aim(LivingEntity target, Vec3 eyes, Vec3 look, Vec3 eyeEnd, double lockCos) {
        var box = target.getBoundingBox();
        var crosshair = box.clip(eyes, eyeEnd);
        if (crosshair.isPresent()) {
            Vec3 point = crosshair.get();
            // A solid at the same distance takes precedence; avoid choosing the occluded side of a wall.
            if (eyes.distanceToSqr(point) < eyes.distanceToSqr(eyeEnd))
                return new Aim(target, point, true, eyes.distanceToSqr(point));
        }
        Vec3 point = box.getCenter();
        Vec3 delta = point.subtract(eyes);
        if (delta.lengthSqr() > RANGE * RANGE || delta.normalize().dot(look) < lockCos) return null;
        return new Aim(target, point, false, delta.lengthSqr());
    }

    static @Nullable LivingEntity retarget(ServerLevel level, Rac1DevastatorMissile missile, ServerPlayer shooter,
                                            @Nullable Entity skip) {
        Vec3 from = missile.position();
        return level.getEntitiesOfClass(LivingEntity.class, new AABB(from, from).inflate(RETARGET_RANGE),
                        target -> target != skip && target instanceof Enemy && mayDamage(shooter, target)).stream()
                .filter(target -> {
                    Vec3 point = target.getBoundingBox().getCenter();
                    return point.distanceToSqr(from) <= RETARGET_RANGE * RETARGET_RANGE
                            && visible(level, missile, from, point)
                            && visible(level, shooter, shooter.getEyePosition(), point);
                })
                .min(Comparator.<LivingEntity>comparingDouble(target -> target.getBoundingBox().getCenter().distanceToSqr(from))
                        .thenComparingInt(Entity::getId))
                .orElse(null);
    }

    static boolean mayDamage(ServerPlayer shooter, LivingEntity target) {
        if (target == shooter || !target.isAlive() || target.isSpectator() || target.isInvulnerable()
                || shooter.isAlliedTo(target) || target.isAlliedTo(shooter)) return false;
        if (target instanceof Player player) {
            return !player.getAbilities().invulnerable && shooter.getServer().isPvpAllowed()
                    && shooter.canHarmPlayer(player);
        }
        return true;
    }

    static Vec3 stepVelocity(Vec3 velocity, @Nullable Vec3 toward) {
        Vec3 heading = velocity.normalize();
        if (toward != null) {
            Vec3 desired = toward.normalize();
            double dot = heading.dot(desired);
            if (dot >= Math.cos(TURN)) {
                heading = desired;
            } else {
                Vec3 lateral = desired.subtract(heading.scale(dot)).normalize();
                if (lateral.lengthSqr() > 0) {
                    heading = heading.scale(Math.cos(TURN)).add(lateral.scale(Math.sin(TURN))).normalize();
                }
            }
        }
        // Twenty source units/sec adapted as one block/tick, with three canonical easing updates per tick.
        double speed = velocity.length();
        return heading.scale(speed + (1 - speed) * ACCELERATION);
    }

    static Vec3 nearest(AABB box, Vec3 point) {
        return new Vec3(Mth.clamp(point.x, box.minX, box.maxX), Mth.clamp(point.y, box.minY, box.maxY),
                Mth.clamp(point.z, box.minZ, box.maxZ));
    }

    static boolean visible(ServerLevel level, Entity source, Vec3 from, Vec3 to) {
        return loaded(level, new AABB(from, to)) && clip(level, source, from, to).getType() == HitResult.Type.MISS;
    }

    static HitResult clip(ServerLevel level, Entity source, Vec3 from, Vec3 to) {
        return TriangleRays.clip(level, new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, source));
    }

    static boolean loaded(ServerLevel level, AABB bounds) {
        var lo = BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ);
        var hi = BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ);
        return !level.isOutsideBuildHeight(lo) && !level.isOutsideBuildHeight(hi)
                && level.getWorldBorder().isWithinBounds(lo) && level.getWorldBorder().isWithinBounds(hi)
                && level.hasChunksAt(lo, hi);
    }
}
