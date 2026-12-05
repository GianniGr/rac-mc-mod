package com.github.giannigr.racmc.gameplay.weapons.drone;

import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

final class DroneGeometry {
    static final int CAPACITY = 6;
    static final double ORBIT_SPEED = .5;
    static final double ATTACK_SPEED = .85;
    static final double OWNER_TETHER = 8;
    static final double GUARD_RADIUS = 4;
    static final double INTERCEPT_RADIUS = 6;
    static final double CONTACT_RADIUS = .25;
    static final int LIFETIME = 20 * 30;
    static final int FADE = 10;

    private DroneGeometry() {}

    static Vec3 orbit(Vec3 feet, long ticks, int slot) {
        double phase = ticks * .15 + slot * (Math.PI * 2 / CAPACITY);
        return feet.add(Math.cos(phase), 1.18 + .23 * Math.sin(phase * 2 + slot), Math.sin(phase));
    }

    static Vec3 limited(Vec3 movement, double maximum) {
        double length = movement.length();
        return length > maximum ? movement.scale(maximum / length) : movement;
    }

    static Vec3 chase(Vec3 start, Vec3 aim, Vec3 motion, double leadTicks) {
        return limited(aim.add(limited(motion.scale(leadTicks), .9)).subtract(start).scale(.48), ATTACK_SPEED);
    }

    static boolean within(Vec3 feet, Vec3 target, double radius) {
        return feet.distanceToSqr(target) <= radius * radius;
    }

    static Vec3 contact(Vec3 from, Vec3 to, AABB bounds, double radius) {
        var expanded = bounds.inflate(radius);
        return expanded.contains(from) ? from : expanded.clip(from, to).orElse(null);
    }

    /** Sweep both participants in their relative frame, then resolve the drone's world contact. */
    static Vec3 movingContact(Vec3 from, Vec3 to, AABB receiver, Vec3 motion) {
        var relativeEnd = to.subtract(limited(motion, 1.5));
        var hit = contact(from, relativeEnd, receiver, CONTACT_RADIUS);
        if (hit == null || hit.equals(from)) return hit;
        double progress = from.distanceTo(hit) / from.distanceTo(relativeEnd);
        return from.lerp(to, progress);
    }

    static boolean loaded(ServerLevel level, AABB area) {
        var lo = BlockPos.containing(area.minX, area.minY, area.minZ);
        var hi = BlockPos.containing(area.maxX, area.maxY, area.maxZ);
        return !level.isOutsideBuildHeight(lo) && !level.isOutsideBuildHeight(hi)
                && level.getWorldBorder().isWithinBounds(lo) && level.getWorldBorder().isWithinBounds(hi)
                && level.hasChunksAt(lo, hi);
    }

    static boolean clear(ServerLevel level, Entity context, Vec3 from, Vec3 to) {
        var area = new AABB(from, to).inflate(.01);
        if (!loaded(level, area) || TriangleRays.clip(level, new ClipContext(from, to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, context)).getType() != HitResult.Type.MISS) return false;
        // Moving solid terrain remains an obstruction and is never a contact receiver.
        return level.getEntitiesOfClass(FallingBlockEntity.class, area,
                carrier -> !carrier.isRemoved() && contact(from, to, carrier.getBoundingBox(), 0) != null)
                .isEmpty();
    }
}
