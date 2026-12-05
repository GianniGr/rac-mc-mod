package com.github.giannigr.racmc.gameplay.worldgen;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.gameplay.worldgen.Rac1AuthoredObjects.Key;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Separate wall policy. Only a trusted, server-resolved weapon adapter can offer an impact. */
public final class Rac1AuthoredWallHits {
    public enum Contact { IMPACT, MELEE }

    private Rac1AuthoredWallHits() {}

    public static boolean strike(ServerLevel level, Key key, UUID incarnation, Contact contact,
                                 Vec3 from, Vec3 to) {
        if (!level.getServer().isSameThread() || contact != Contact.IMPACT
                || !valid(from) || !valid(to) || from.distanceToSqr(to) > 36) return false;
        var start = BlockPos.containing(from);
        var end = BlockPos.containing(to);
        // The entire ray stays in one already loaded chunk.
        if (!new ChunkPos(start).equals(new ChunkPos(end))
                || !Rac1AuthoredObjects.loaded(level, start) || !Rac1AuthoredObjects.loaded(level, end)) return false;
        var ray = new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                CollisionContext.empty());
        var hit = LevelTriangleMeshes.get(level).isPresent()
                ? TriangleRays.clip(level, ray) : TriangleRays.clipLoadedBlocks(level, ray);
        return hit instanceof BlockHitResult block && !TriangleRays.misses(block)
                && Rac1AuthoredObjects.removeImpactWall(level, key, incarnation, block.getBlockPos());
    }

    private static boolean valid(Vec3 point) {
        return point != null && Math.abs(point.x) < 30_000_000 && Math.abs(point.z) < 30_000_000
                && Math.abs(point.y) < 2048;
    }
}
