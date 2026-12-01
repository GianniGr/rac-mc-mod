package com.github.giannigr.racmc.item.weapon.morph;

import com.github.giannigr.racmc.item.weapon.RangedCrateHits;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Eight-block beam with the source's short-range and narrow-cone creature acquisition. */
public final class MorphORayAim {
    static final double RANGE = 8;
    private static final double CONE = Math.cos(Math.toRadians(10));

    record Sample(Vec3 start, Vec3 end, Mob target) {}

    private MorphORayAim() {}

    static Sample resolve(ServerPlayer owner, Mob held) {
        Vec3 eye = owner.getEyePosition();
        Vec3 look = owner.getLookAngle();
        Vec3 yaw = Vec3.directionFromRotation(0, owner.getYRot());
        Vec3 side = yaw.cross(new Vec3(0, 1, 0));
        if (owner.getMainArm() == HumanoidArm.LEFT) side = side.scale(-1);
        Vec3 muzzle = eye.add(look.scale(.47)).add(side.scale(.24)).add(0, -.24, 0);
        if (!finite(muzzle) || !finite(look) || !clear(owner, eye, muzzle)) return null;

        Vec3 straight = muzzle.add(look.scale(RANGE));
        Vec3 stop = terrainEnd(owner, muzzle, straight);
        if (stop == null) return null;
        var creatures = owner.serverLevel().getEntitiesOfClass(LivingEntity.class,
                new AABB(muzzle, muzzle).inflate(RANGE + 1), e -> e != owner && e.isPickable() && e.isAlive()
                        && !MorphORayConversion.staged(owner.serverLevel(), e));

        // A direct intersection with any living entity stops the free ray, even when protected.
        Sample direct = new Sample(muzzle, stop, null);
        double limit = muzzle.distanceToSqr(stop);
        for (var creature : creatures) {
            var hit = entry(creature.getBoundingBox(), muzzle, stop);
            if (hit == null || muzzle.distanceToSqr(hit) >= limit) continue;
            limit = muzzle.distanceToSqr(hit);
            direct = new Sample(muzzle, hit, creature instanceof Mob mob && MorphORayConversion.eligible(owner, mob)
                    && clear(owner, eye, hit) ? mob : null);
        }
        if (direct.target() != null || !direct.end().equals(stop)) return direct;

        Mob best = null;
        int priority = Integer.MAX_VALUE;
        double distance = RANGE * RANGE;
        for (var creature : creatures) {
            if (!(creature instanceof Mob mob) || !MorphORayConversion.eligible(owner, mob)) continue;
            Vec3 point = mob.getBoundingBox().getCenter();
            Vec3 delta = point.subtract(muzzle);
            double squared = delta.lengthSqr();
            if (squared > RANGE * RANGE) continue;
            Vec3 flat = new Vec3(point.x - eye.x, 0, point.z - eye.z);
            boolean close = squared < 2.5 * 2.5 && Math.abs(delta.y) < 2 && yaw.dot(flat.normalize()) > .5;
            if (!close && look.dot(delta.normalize()) < CONE) continue;
            int rank = mob == held ? 0 : close ? 1 : 2;
            if (rank > priority || (rank == priority && (squared > distance
                    || (squared == distance && mob.getId() > best.getId())))) continue;
            if (!clear(owner, eye, point) || !clear(owner, muzzle, point)) continue;
            boolean obstructed = creatures.stream().anyMatch(other -> other != mob
                    && (entry(other.getBoundingBox(), muzzle, point) != null
                    || entry(other.getBoundingBox(), eye, point) != null));
            if (obstructed) continue;
            best = mob;
            priority = rank;
            distance = squared;
        }
        if (best == null) return direct;
        Vec3 point = best.getBoundingBox().getCenter();
        var hit = entry(best.getBoundingBox(), muzzle, point);
        return new Sample(muzzle, hit == null ? point : hit, best);
    }

    public static boolean clear(Player owner, Vec3 start, Vec3 end) {
        var clipped = terrainEnd(owner, start, end);
        return clipped != null && clipped.equals(end);
    }

    private static Vec3 terrainEnd(Player owner, Vec3 from, Vec3 to) {
        if (!finite(from) || !finite(to)) return null;
        var level = owner.level();
        var a = BlockPos.containing(from);
        var b = BlockPos.containing(to);
        if (!level.hasChunksAt(a, b) || level.isOutsideBuildHeight(a) || level.isOutsideBuildHeight(b)
                || !level.getWorldBorder().isWithinBounds(a) || !level.getWorldBorder().isWithinBounds(b)) return null;
        var wall = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        Vec3 end = wall.getType() == HitResult.Type.BLOCK ? shy(from, wall.getLocation()) : to;
        Vec3 limit = end;
        for (var crate : level.getEntitiesOfClass(FallingBlockEntity.class, new AABB(from, end).inflate(.01),
                e -> !e.isRemoved() && RangedCrateHits.eligible(e.getBlockState()))) {
            var hit = entry(crate.getBoundingBox(), from, limit);
            if (hit != null && hit.distanceToSqr(from) <= end.distanceToSqr(from)) end = shy(from, hit);
        }
        return end;
    }

    private static Vec3 shy(Vec3 from, Vec3 hit) {
        double length = from.distanceTo(hit);
        return length <= .015 ? from : hit.lerp(from, .015 / length);
    }

    private static Vec3 entry(AABB bounds, Vec3 from, Vec3 to) {
        return bounds.contains(from) ? from : bounds.clip(from, to).orElse(null);
    }

    static boolean finite(Vec3 vector) {
        return Double.isFinite(vector.x) && Double.isFinite(vector.y) && Double.isFinite(vector.z);
    }
}
