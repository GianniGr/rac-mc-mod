package com.github.giannigr.racmc.levels.rac1.kerwan;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismCollision;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Loaded-only clearance. Baked release clipping does not exempt any live obstacle. */
final class KerwanCableSpace {
    private KerwanCableSpace() {}

    static boolean accepts(ServerPlayer player, TriangleMesh mesh, AABB body, Vec3 request, Vec3 expected) {
        var level = player.serverLevel();
        var area = body.expandTowards(request).inflate(.001, player.maxUpStep() + .001, .001);
        var blocks = NovalisTerrainSupport.loadedBlocks(level, area);
        if (blocks == null || mesh.overlaps(body) || !ready(player, area)) return false;
        var shapes = new ArrayList<VoxelShape>();
        blocks.getBlockCollisions(player, area).forEach(shapes::add);
        var pieces = NovalisMechanismCollision.pieces(level, area);
        var resolved = TriangleMovement.resolve(mesh, pieces, body, request, shapes, false, 0).displacement();
        var destination = body.move(expected);
        if (!TriangleMovement.reaches(resolved, expected) || mesh.overlaps(destination)
                || !blocks.noBlockCollision(player, destination)) return false;
        // Even when the original baked wall would clip travel, added blocks do not acquire that allowance.
        return TriangleMovement.reaches(TriangleMovement.resolve(null, pieces, body, expected, shapes, false, 0)
                .displacement(), expected) && BlockPos.betweenClosedStream(body.expandTowards(expected).deflate(.00001))
                .noneMatch(pos -> !blocks.getFluidState(pos).isEmpty()
                        || EntityType.PLAYER.isBlockDangerous(blocks.getBlockState(pos)));
    }

    static boolean landingReady(ServerPlayer player, Vec3 landing) {
        var body = player.getBoundingBox().move(landing.subtract(player.position()));
        return ready(player, body) && NovalisTerrainSupport.hasSafeSupport(player.serverLevel(), player, body);
    }

    private static boolean ready(ServerPlayer player, AABB area) {
        var level = player.serverLevel();
        var chunks = NovalisTerrainSupport.requiredChunks(area);
        return !chunks.isEmpty() && chunks.stream().allMatch(pos -> level.areEntitiesLoaded(pos.toLong()))
                && level.getEntities(player, area, entity -> entity.isAlive() && !entity.isSpectator()
                        && (entity.isPickable() || entity.canBeCollidedWith())).isEmpty();
    }
}
