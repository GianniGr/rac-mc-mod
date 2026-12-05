package com.github.giannigr.racmc.gameplay.weapons;

import com.github.giannigr.racmc.gameplay.collision.Rac1ExplosiveHits;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** The living-target portion of the Gold decoy, creature shot and chicken bursts. */
public final class Rac1ActorBurst {
    private Rac1ActorBurst() {}

    public static void hurt(ServerLevel level, Entity actor, ServerPlayer owner, Vec3 origin, double radius,
                            float damage, BooleanSupplier current) {
        hurt(level, actor, owner, origin, radius, damage, null, current);
    }

    public static void hurt(ServerLevel level, Entity actor, ServerPlayer owner, Vec3 origin, double radius,
                            float damage, @Nullable LivingEntity direct, BooleanSupplier current) {
        var area = new AABB(origin, origin).inflate(radius);
        var min = BlockPos.containing(area.minX, area.minY, area.minZ);
        var max = BlockPos.containing(area.maxX, area.maxY, area.maxZ);
        if (level.isOutsideBuildHeight(min) || level.isOutsideBuildHeight(max) || !level.hasChunksAt(min, max)
                || !level.getWorldBorder().isWithinBounds(min) || !level.getWorldBorder().isWithinBounds(max)) return;
        var targets = level.getEntitiesOfClass(LivingEntity.class, area,
                target -> target != actor && target != direct && mayHit(level, owner, target)
                        && visible(level, actor, origin, target, radius));
        var source = level.damageSources().explosion(actor, owner);
        var wall = Rac1ExplosiveHits.captureBlast(level, source, origin, origin, radius,
                point -> clearOfCrates(level, origin, point));
        for (var target : targets) {
            if (!current.getAsBoolean()) return;
            if (mayHit(level, owner, target) && !target.isInvulnerableTo(source)
                    && visible(level, actor, origin, target, radius)) {
                target.hurt(source, damage);
            }
        }
        if (wall != null) wall.commit(current);
    }

    private static boolean mayHit(ServerLevel level, ServerPlayer owner, LivingEntity target) {
        if (target == owner || target.level() != level || !target.isAlive() || target.isRemoved()
                || !target.isPickable() || target.isSpectator() || owner.isAlliedTo(target) || target.isAlliedTo(owner)
                || !level.mayInteract(owner, target.blockPosition())) return false;
        if (target instanceof OwnableEntity pet && (owner.getUUID().equals(pet.getOwnerUUID())
                || pet.getOwner() instanceof Player keeper && (owner.isAlliedTo(keeper) || keeper.isAlliedTo(owner)))) {
            return false;
        }
        return !(target instanceof Player player) || level.getServer().isPvpAllowed()
                && owner.canHarmPlayer(player) && !player.getAbilities().invulnerable;
    }

    private static boolean visible(ServerLevel level, Entity actor, Vec3 origin, LivingEntity target, double radius) {
        var box = target.getBoundingBox();
        var nearest = new Vec3(Math.clamp(origin.x, box.minX, box.maxX), Math.clamp(origin.y, box.minY, box.maxY),
                Math.clamp(origin.z, box.minZ, box.maxZ));
        if (origin.distanceToSqr(nearest) > radius * radius) return false;
        var hit = TriangleRays.clip(level, new ClipContext(origin, nearest, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, actor));
        return hit.getType() == HitResult.Type.MISS && clearOfCrates(level, origin, nearest);
    }

    private static boolean clearOfCrates(ServerLevel level, Vec3 origin, Vec3 target) {
        for (var crate : level.getEntitiesOfClass(FallingBlockEntity.class, new AABB(origin, target).inflate(.01),
                falling -> !falling.isRemoved() && RangedCrateHits.eligible(falling.getBlockState()))) {
            var bounds = crate.getBoundingBox();
            if (bounds.contains(origin) || bounds.contains(target) || bounds.clip(origin, target).isPresent()) {
                return false;
            }
        }
        return true;
    }
}
