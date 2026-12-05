package com.github.giannigr.racmc.presentation.audio.level;

import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import net.minecraft.world.phys.Vec3;

/** Class 6 uses the player's feet and the authored inverse basis, not an axis-aligned world box. */
record NovalisMusicBox(Vec3 center, Vec3 x, Vec3 y, Vec3 z, Request negative, Request positive) {
    record Request(int track, int stinger) {}

    static NovalisMusicBox fromSource(Vec3 center, Vec3 x, Vec3 y, Vec3 z, Request negative, Request positive) {
        return new NovalisMusicBox(NovalisLevel.sourceToWorld(center.x, center.y, center.z),
                worldProjection(x), worldProjection(y), worldProjection(z), negative, positive);
    }

    private static Vec3 worldProjection(Vec3 sourceRow) {
        return NovalisLevel.sourceToWorldDirection(sourceRow.x, sourceRow.y, sourceRow.z)
                .scale(1 / NovalisLevel.BLOCKS_PER_SOURCE_UNIT);
    }

    Vec3 local(Vec3 world) {
        Vec3 offset = world.subtract(center);
        return new Vec3(x.dot(offset), y.dot(offset), z.dot(offset));
    }

    static double extent(Vec3 local) {
        return Math.max(Math.abs(local.x), Math.max(Math.abs(local.y), Math.abs(local.z)));
    }
}
