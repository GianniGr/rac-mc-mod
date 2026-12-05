package com.github.giannigr.racmc.gameplay.weapons.decoy;

import com.github.giannigr.racmc.gameplay.weapons.RangedCrateHits;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

/** Minecraft adaptation: the cast's existing physical footprint can touch one crate. */
record DecoyCrateContact(AABB box, Vec3 motion, RangedCrateHits.Contact crate) {
    static @Nullable DecoyCrateContact take(ServerLevel level, Rac1Decoy decoy, AABB box, Vec3 motion) {
        var target = first(level, decoy, box, motion);
        return target == null ? null : new DecoyCrateContact(box, motion, target);
    }

    boolean stillVisible(ServerLevel level, Rac1Decoy decoy) {
        return crate.sameTarget(first(level, decoy, box, motion));
    }

    private static @Nullable RangedCrateHits.Contact first(ServerLevel level, Rac1Decoy decoy, AABB box, Vec3 motion) {
        if (motion.lengthSqr() < 1E-10) return null;
        var volume = box.expandTowards(motion).inflate(1.0E-6);
        if (!decoy.withinLoadedWorld(level, volume)) return null;
        var from = box.getCenter();
        var end = from.add(motion);
        var context = CollisionContext.of(decoy);
        double closest = Double.POSITIVE_INFINITY;
        RangedCrateHits.Contact target = null;
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(volume.minX, volume.minY, volume.minZ),
                BlockPos.containing(volume.maxX, volume.maxY, volume.maxZ))) {
            var state = level.getBlockState(pos);
            for (var local : state.getCollisionShape(level, pos, context).toAabbs()) {
                double distance = entry(box, from, end, local.move(pos));
                if (distance < closest) {
                    closest = distance;
                    target = RangedCrateHits.capture(level, pos);
                } else if (target != null && distance == closest && !RangedCrateHits.eligible(state)) {
                    target = null; // Opaque boundary ties never grant a new crate contact.
                }
            }
        }
        for (var carrier : level.getEntitiesOfClass(FallingBlockEntity.class, volume, e -> !e.isRemoved())) {
            double distance = entry(box, from, end, carrier.getBoundingBox());
            if (distance < closest) {
                closest = distance;
                target = RangedCrateHits.capture(level, carrier);
            } else if (target != null && distance == closest && !RangedCrateHits.eligible(carrier.getBlockState())) {
                target = null;
            }
        }
        return target;
    }

    private static double entry(AABB moving, Vec3 from, Vec3 to, AABB stationary) {
        var expanded = stationary.inflate(moving.getXsize() * .5, moving.getYsize() * .5, moving.getZsize() * .5);
        if (expanded.contains(from)) return 0;
        var point = expanded.clip(from, to).orElse(null);
        return point == null ? Double.POSITIVE_INFINITY : from.distanceToSqr(point);
    }
}
