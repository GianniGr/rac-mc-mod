package com.github.giannigr.racmc.item.weapon.drone;

import com.github.giannigr.racmc.item.weapon.RangedCrateHits;
import java.util.UUID;
import org.jetbrains.annotations.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Minecraft adaptation: one paid drone may follow a directly aimed crate and strike on contact. */
record DroneCrateContact(HitResult target, RangedCrateHits.Contact initial, @Nullable UUID fallingReward) {
    static @Nullable DroneCrateContact aimed(ServerPlayer owner) {
        var eye = owner.getEyePosition();
        var level = owner.serverLevel();
        var hit = trace(level, owner, eye, eye.add(owner.getLookAngle().scale(DroneGeometry.INTERCEPT_RADIUS)));
        var contact = RangedCrateHits.capture(level, hit);
        if (contact == null) return null;
        var falling = hit instanceof EntityHitResult direct ? (FallingBlockEntity) direct.getEntity() : null;
        return new DroneCrateContact(hit, contact, falling == null ? null : falling.blockData.getUUID("BoltRewardId"));
    }

    @Nullable Vec3 aim(ServerLevel level) {
        if (target instanceof BlockHitResult block) {
            return initial.stillCurrent() ? Vec3.atCenterOf(block.getBlockPos()) : null;
        }
        var carrier = (FallingBlockEntity) ((EntityHitResult) target).getEntity();
        var data = carrier.blockData;
        return !carrier.isRemoved() && carrier.level() == level && level.getEntity(carrier.getUUID()) == carrier
                && data != null && data.hasUUID("BoltRewardId") && fallingReward.equals(data.getUUID("BoltRewardId"))
                && !data.getBoolean("BoltRewardConsumed") ? carrier.getBoundingBox().getCenter() : null;
    }

    boolean matches(@Nullable HitResult hit) {
        if (hit instanceof BlockHitResult block && target instanceof BlockHitResult selected) {
            return hit.getType() == HitResult.Type.BLOCK && block.getBlockPos().equals(selected.getBlockPos());
        }
        return hit instanceof EntityHitResult direct && target instanceof EntityHitResult selected
                && direct.getEntity() == selected.getEntity();
    }

    static @Nullable HitResult trace(ServerLevel level, Entity context, Vec3 from, Vec3 to) {
        var area = new AABB(from, to).inflate(.01);
        if (!DroneGeometry.loaded(level, area)) return null;
        var wall = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, context));
        var end = wall.getType() == HitResult.Type.BLOCK ? wall.getLocation() : to;
        var owner = context instanceof DroneEntity drone ? drone.getOwner() : context;
        EntityHitResult nearest = null;
        double closest = end.distanceToSqr(from);
        for (var entity : level.getEntities(context, area, e -> !e.isRemoved() && e != owner
                && (e instanceof FallingBlockEntity || e instanceof LivingEntity && e.isPickable() && !e.isSpectator()))) {
            var box = entity.getBoundingBox();
            var point = box.contains(from) ? from : box.clip(from, end).orElse(null);
            if (point == null) continue;
            double distance = point.distanceToSqr(from);
            if (distance < closest || distance == closest && nearest != null && entity.getId() < nearest.getEntity().getId()) {
                nearest = new EntityHitResult(entity, point);
                closest = distance;
            }
        }
        return nearest == null ? wall : nearest;
    }
}
