package com.github.giannigr.racmc.gameplay.trigger;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Loaded, full-body foot contact for a verified plate that is installed in normal movement. */
public final class AuthoredPlateContact {
    public static final Vec3 CONTACT = new Vec3(0, -1.0 / 1024, 0);
    public static final double TIE = 1e-4;

    private AuthoredPlateContact() {}

    public static boolean supported(ServerLevel level, ServerPlayer player, TriangleMesh plate, TriangleMesh baked) {
        var body = player.getBoundingBox();
        var path = body.expandTowards(CONTACT).inflate(TIE);
        var blocks = loaded(level, path);
        if (player.level() != level || blocks == null || !blocks.noBlockCollision(player, path)
                || !level.getEntityCollisions(player, body).isEmpty()
                || BlockPos.betweenClosedStream(path.deflate(TIE)).anyMatch(pos ->
                        !blocks.getFluidState(pos).isEmpty() || EntityType.PLAYER.isBlockDangerous(blocks.getBlockState(pos)))) {
            return false;
        }
        var owner = plate.sweep(body, CONTACT);
        var terrain = baked.sweep(body, CONTACT);
        var hit = owner.contact().orElse(null);
        return !owner.embedded() && !terrain.embedded() && hit != null && hit.normal().y >= Math.sqrt(.5)
                && terrain.contact().filter(other -> (other.fraction() - hit.fraction()) * -CONTACT.y <= TIE).isEmpty();
    }

    public static @Nullable CollisionGetter loaded(ServerLevel level, AABB area) {
        if (!level.getServer().isSameThread()) return null;
        var chunks = NovalisTerrainSupport.requiredChunks(area);
        if (chunks.isEmpty()) return null;
        for (var pos : chunks) {
            var chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk == null || chunk.getFullStatus() != FullChunkStatus.ENTITY_TICKING
                    || !level.areEntitiesLoaded(pos.toLong()) || !level.isPositionEntityTicking(pos.getWorldPosition())) {
                return null;
            }
        }
        return NovalisTerrainSupport.loadedBlocks(level, area);
    }
}
