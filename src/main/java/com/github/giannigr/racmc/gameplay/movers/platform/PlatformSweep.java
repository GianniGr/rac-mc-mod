package com.github.giannigr.racmc.gameplay.movers.platform;

import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismCollision;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisMeshContacts;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStones;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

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

    /**
     * Plan lateral player pushes as part of the same accepted translation as the mover and its riders.
     * The caller supplies real contacts and a check for bodies already embedded at the current pose.
     * An entire blocked batch stays put, including if native edits or other moving solids pin a player.
     */
    public static @Nullable List<ServerPlayer> sidePushes(ServerLevel level, Entity mover, Vec3 step,
            List<Entity> contacts, List<Entity> riders, Predicate<AABB> embedded,
            Predicate<Entity> occupant, Predicate<MovingTriangleViews.Surface> ownSurface) {
        if (contacts.isEmpty()) return List.of();
        if (!lateral(step)) return null;
        var pushed = new ArrayList<ServerPlayer>();
        for (var contact : contacts) {
            if (!(contact instanceof ServerPlayer player) || !canPush(player)) return null;
            var body = player.getBoundingBox().minmax(player.getDimensions(Pose.STANDING).makeBoundingBox(player.position()));
            if (embedded.test(body)) return null;
            var swept = body.expandTowards(step);
            if (!loaded(level, swept.inflate(1))) return null;
            var obstacles = level.getEntities(player, swept, actor -> actor != mover && occupant.test(actor)
                    && !contacts.contains(actor) && !riders.contains(actor)).stream().map(Entity::getBoundingBox).toList();
            if (!clear(level, player, body, step, obstacles)
                    || BlockPos.betweenClosedStream(swept.deflate(EPSILON)).anyMatch(pos ->
                            EntityType.PLAYER.isBlockDangerous(level.getBlockState(pos))
                                    || !level.getFluidState(pos).isEmpty())
                    || NovalisMechanismCollision.pieces(level, swept).stream().anyMatch(piece -> piece.sweep(body, step) < 1)
                    || WaterworksStones.nativeTops(level, swept).stream().anyMatch(top -> {
                        var hit = top.sweep(body, step);
                        return hit.embedded() || hit.contact().filter(contactHit -> contactHit.fraction() < 1).isPresent();
                    })
                    || MovingTriangleViews.candidates(level, swept).stream().filter(surface -> !ownSurface.test(surface))
                        .anyMatch(surface -> surface.mesh() == null || !NovalisMeshContacts.clearSweep(surface.mesh(), body, step))) {
                return null;
            }
            pushed.add(player);
        }
        return pushed;
    }

    static boolean lateral(Vec3 step) {
        // A nearly horizontal authored stroke can have a small height delta; lifts and overhead
        // impacts use the existing top-carry and crush checks instead of pushing bystanders vertically.
        return step.horizontalDistanceSqr() > EPSILON * EPSILON
                && Math.abs(step.y) <= step.horizontalDistance() * .001;
    }

    private static boolean canPush(ServerPlayer player) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.noPhysics
                && !player.isPassenger() && !player.isVehicle() && !player.isSleeping()
                && !player.isSwimming() && !player.isFallFlying() && !player.getAbilities().flying
                && player.connection instanceof PlatformMovement movement
                && player.connection.isAcceptingMessages() && movement.canCarryOnPlatform();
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
