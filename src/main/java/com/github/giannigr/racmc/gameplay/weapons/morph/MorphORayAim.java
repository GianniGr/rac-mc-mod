package com.github.giannigr.racmc.gameplay.weapons.morph;

import com.github.giannigr.racmc.gameplay.weapons.RangedCrateHits;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Eight-block beam with the source's short-range and narrow-cone creature acquisition. */
public final class MorphORayAim {
    static final double RANGE = 8;
    private static final double ACQUIRE_CONE = Math.cos(Math.toRadians(10));
    private static final double RETAIN_CONE = Math.cos(Math.toRadians(14));

    record Sample(Vec3 start, Vec3 end, Mob target, @Nullable RangedCrateHits.Contact crate) {}
    private record LivingHit(LivingEntity entity, Vec3 point) {}
    private record TerrainContact(Vec3 end, @Nullable HitResult hit) {}

    private MorphORayAim() {}

    static Sample resolve(ServerPlayer owner, Mob held) {
        Vec3 eye = owner.getEyePosition();
        Vec3 look = owner.getLookAngle();
        Vec3 yaw = Vec3.directionFromRotation(0, owner.getYRot());
        Vec3 side = yaw.cross(new Vec3(0, 1, 0));
        if (owner.getMainArm() == HumanoidArm.LEFT) side = side.scale(-1);
        Vec3 muzzle = eye.add(look.scale(.47)).add(side.scale(.24)).add(0, -.24, 0);
        if (!clear(owner, eye, muzzle)) return null;

        var creatures = owner.serverLevel().getEntitiesOfClass(LivingEntity.class,
                new AABB(eye, eye).inflate(RANGE + 1), e -> e != owner && e.isPickable() && e.isAlive()
                        && !MorphORayConversion.staged(owner.serverLevel(), e));

        // Do not hand a held meter to a second mob just because it crosses the reticle.
        // The extra angular margin never relaxes terrain, entity occlusion or range checks.
        if (held != null && creatures.contains(held) && MorphORayConversion.eligible(owner, held)) {
            Vec3 point = assistedPoint(held, eye, look, yaw, muzzle, RETAIN_CONE);
            var contact = contact(owner, creatures, held, eye, look, muzzle, point);
            if (contact != null) return contact;
        }

        var eyeTrace = terrainContact(owner, eye, eye.add(look.scale(RANGE)));
        if (eyeTrace == null) return null;
        var eyeHit = firstLiving(creatures, null, eye, eyeTrace.end());
        if (eyeHit != null && eyeHit.entity() instanceof Mob mob && MorphORayConversion.eligible(owner, mob)) {
            var contact = contact(owner, creatures, mob, eye, look, muzzle, eyeHit.point());
            if (contact != null) return contact;
        }

        Sample best = null;
        int priority = Integer.MAX_VALUE;
        double distance = Double.POSITIVE_INFINITY;
        for (var creature : creatures) {
            if (!(creature instanceof Mob mob) || !MorphORayConversion.eligible(owner, mob)) continue;
            Vec3 center = mob.getBoundingBox().getCenter();
            int rank = close(center, eye, yaw, muzzle) ? 0 : 1;
            double squared = eye.distanceToSqr(center);
            if (rank > priority || rank == priority && (squared > distance
                    || squared == distance && mob.getId() > best.target().getId())) continue;
            Vec3 point = assistedPoint(mob, eye, look, yaw, muzzle, ACQUIRE_CONE);
            var contact = contact(owner, creatures, mob, eye, look, muzzle, point);
            if (contact == null) continue;
            best = contact;
            priority = rank;
            distance = squared;
        }
        if (best != null) return best;

        // With no target, converge on the reticle's stop, clipped again from the hand.
        Vec3 end = eyeHit == null ? eyeTrace.end() : eyeHit.point();
        if (eyeHit == null && RangedCrateHits.capture(owner.serverLevel(), eyeTrace.hit()) != null) {
            end = throughFace(muzzle, eyeTrace.hit().getLocation());
        }
        if (end.subtract(muzzle).dot(look) <= 0) return null;
        var stop = terrainContact(owner, muzzle, end);
        if (stop == null) return null;
        var blocker = firstLiving(creatures, null, muzzle, stop.end());
        if (blocker != null) return new Sample(muzzle, blocker.point(), null, null);
        var crate = RangedCrateHits.capture(owner.serverLevel(), stop.hit());
        if (crate != null) {
            // Both the reticle and the physical beam must have clear access to this same crate.
            var sight = terrainContact(owner, eye, throughFace(eye, stop.hit().getLocation()));
            if (sight == null || !crate.sameTarget(RangedCrateHits.capture(owner.serverLevel(), sight.hit()))
                    || firstLiving(creatures, null, eye, sight.end()) != null) crate = null;
        }
        return new Sample(muzzle, stop.end(), null, crate);
    }

    private static Vec3 assistedPoint(Mob mob, Vec3 eye, Vec3 look, Vec3 yaw, Vec3 muzzle, double cone) {
        var bounds = mob.getBoundingBox();
        Vec3 center = bounds.getCenter();
        double depth = Math.clamp(center.subtract(eye).dot(look), 0, RANGE);
        // The retail cone accounts for target radius. Use the exposed native hitbox
        // rather than requiring its center to line up with the offset hand.
        Vec3 point = interior(bounds, eye.add(look.scale(depth)));
        Vec3 delta = point.subtract(eye);
        return close(center, eye, yaw, muzzle) || delta.dot(look) >= cone * delta.length() ? point : null;
    }

    private static boolean close(Vec3 center, Vec3 eye, Vec3 yaw, Vec3 muzzle) {
        Vec3 flat = new Vec3(center.x - eye.x, 0, center.z - eye.z);
        return center.distanceToSqr(muzzle) < 2.5 * 2.5 && Math.abs(center.y - muzzle.y) < 2
                && yaw.dot(flat) > .5 * flat.length();
    }

    private static Vec3 interior(AABB bounds, Vec3 point) {
        var inner = bounds.deflate(.001);
        return new Vec3(Math.clamp(point.x, inner.minX, inner.maxX), Math.clamp(point.y, inner.minY, inner.maxY),
                Math.clamp(point.z, inner.minZ, inner.maxZ));
    }

    private static Sample contact(ServerPlayer owner, List<LivingEntity> creatures, Mob mob, Vec3 eye,
                                  Vec3 look, Vec3 muzzle, Vec3 point) {
        if (point == null) return null;
        var bounds = mob.getBoundingBox();
        boolean inside = bounds.contains(muzzle);
        if (inside) {
            // A point-blank muzzle can already be in the model. End inside the
            // target along the bore rather than reporting a zero-length miss.
            Vec3 ahead = interior(bounds, muzzle.add(look.scale(.18)));
            if (ahead.distanceToSqr(muzzle) >= .0001) point = ahead;
        }
        if (muzzle.distanceToSqr(point) > RANGE * RANGE || eye.distanceToSqr(point) > RANGE * RANGE
                || !clear(owner, eye, point) || !clear(owner, muzzle, point)
                || firstLiving(creatures, mob, eye, point) != null || firstLiving(creatures, mob, muzzle, point) != null) {
            return null;
        }
        Vec3 surface = inside ? null : entry(bounds, muzzle, point);
        return new Sample(muzzle, surface == null ? point : surface, mob, null);
    }

    private static LivingHit firstLiving(List<LivingEntity> creatures, LivingEntity skip, Vec3 from, Vec3 to) {
        LivingHit best = null;
        double limit = from.distanceToSqr(to);
        for (var creature : creatures) {
            if (creature == skip) continue;
            Vec3 hit = entry(creature.getBoundingBox(), from, to);
            if (hit == null) continue;
            double distance = from.distanceToSqr(hit);
            if (distance < limit || best != null && distance == limit && creature.getId() < best.entity().getId()) {
                best = new LivingHit(creature, hit);
                limit = distance;
            }
        }
        return best;
    }

    public static boolean clear(Player owner, Vec3 start, Vec3 end) {
        var clipped = terrainContact(owner, start, end);
        return clipped != null && clipped.end().equals(end);
    }

    private static @Nullable TerrainContact terrainContact(Player owner, Vec3 from, Vec3 to) {
        if (!finite(from) || !finite(to)) return null;
        var level = owner.level();
        var a = BlockPos.containing(from);
        var b = BlockPos.containing(to);
        if (!level.hasChunksAt(a, b) || level.isOutsideBuildHeight(a) || level.isOutsideBuildHeight(b)
                || !level.getWorldBorder().isWithinBounds(a) || !level.getWorldBorder().isWithinBounds(b)) return null;
        var wall = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner));
        HitResult hit = wall.getType() == HitResult.Type.BLOCK ? wall : null;
        Vec3 end = hit != null ? shy(from, hit.getLocation()) : to;
        Vec3 limit = end;
        for (var crate : level.getEntitiesOfClass(FallingBlockEntity.class, new AABB(from, end).inflate(.01),
                e -> !e.isRemoved() && RangedCrateHits.eligible(e.getBlockState()))) {
            var entry = entry(crate.getBoundingBox(), from, limit);
            if (entry != null && entry.distanceToSqr(from) <= end.distanceToSqr(from)) {
                hit = new EntityHitResult(crate, entry);
                end = shy(from, entry);
            }
        }
        return new TerrainContact(end, hit);
    }

    private static Vec3 throughFace(Vec3 from, Vec3 impact) {
        return impact.add(impact.subtract(from).normalize().scale(.002));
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
