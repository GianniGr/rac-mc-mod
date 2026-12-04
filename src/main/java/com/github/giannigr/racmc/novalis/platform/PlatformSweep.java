package com.github.giannigr.racmc.novalis.platform;

import com.github.giannigr.racmc.novalis.terrain.NovalisMeshContacts;
import com.github.giannigr.racmc.novalis.terrain.NovalisTerrainSupport;
import java.util.List;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class PlatformSweep {
    private static final double EPSILON = 1E-7;

    private PlatformSweep() {}

    static boolean loaded(ServerLevel level, AABB area) {
        var chunks = NovalisTerrainSupport.requiredChunks(area);
        return !chunks.isEmpty() && chunks.stream().allMatch(pos -> {
            var chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
            return chunk != null && chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL)
                    && level.areEntitiesLoaded(pos.toLong());
        });
    }

    static boolean clear(ServerLevel level, Entity mover, AABB start, Vec3 step, List<AABB> occupied) {
        AABB swept = start.expandTowards(step);
        if (swept.minY < level.getMinBuildHeight() || swept.maxY > level.getMaxBuildHeight()
                || !level.getWorldBorder().isWithinBounds(swept)
                || !loaded(level, swept)) {
            return false;
        }
        for (var shape : level.getBlockCollisions(mover, swept)) {
            for (AABB obstacle : shape.toAabbs()) {
                if (hits(start, step, obstacle)) return false;
            }
        }
        return NovalisMeshContacts.clearSweep(level, start, step)
                && occupied.stream().noneMatch(body -> hits(start, step, body));
    }

    /** Sweep the center against the obstacle expanded by the moving body's half size. */
    public static boolean hits(AABB body, Vec3 step, AABB obstacle) {
        Vec3 start = body.getCenter();
        Vec3 end = start.add(step);
        AABB expanded = obstacle.inflate(body.getXsize() * 0.5 - EPSILON,
                body.getYsize() * 0.5 - EPSILON, body.getZsize() * 0.5 - EPSILON);
        return expanded.contains(start) || expanded.contains(end) || expanded.clip(start, end).isPresent();
    }
}
