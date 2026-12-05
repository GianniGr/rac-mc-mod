package com.github.giannigr.racmc.levels.rac1.novalis;

import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorPadBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

final class NovalisExteriorRoute {
    private static final RoutePoint LANDING = new RoutePoint(NovalisLevel.WORLD_ORIGIN,
            NovalisLevel.sourceToWorldYaw(1.987290));
    private static final RoutePoint GOLD_PARTNER = new RoutePoint(
            NovalisLevel.sourceToWorld(158.973312, 139.313293, 60)
                    .add(0, NovalisExteriorPadBlock.TOP - NovalisLevel.WORLD_ORIGIN.y, 0),
            NovalisLevel.sourceToWorldYaw(0));

    enum Arrival { LANDING, FROM_GOLD_ROOM }

    enum UsePoint { GOLD_LINK, OVERWORLD_DEPARTURE }

    record RoutePoint(Vec3 feet, float yaw) {}

    private NovalisExteriorRoute() {}

    static RoutePoint point(Arrival arrival) {
        return switch (arrival) {
            case LANDING -> LANDING;
            case FROM_GOLD_ROOM -> GOLD_PARTNER;
        };
    }

    static @Nullable UsePoint usePoint(BlockPos pos, BlockState state) {
        if (NovalisExteriorPadBlock.matches(pos, state)) return UsePoint.GOLD_LINK;
        if (matchesDepartureFloor(pos, state)) return UsePoint.OVERWORLD_DEPARTURE;
        return null;
    }

    private static boolean matchesDepartureFloor(BlockPos pos, BlockState state) {
        // The separate, flat landing marker occupies this four-cell floor patch.
        return pos.getY() == 64 && pos.getX() >= 1 && pos.getX() <= 2 && pos.getZ() >= 1 && pos.getZ() <= 2
                && state == Blocks.CHISELED_STONE_BRICKS.defaultBlockState();
    }

    static boolean supportedAt(ServerLevel level, UsePoint use, AABB body) {
        Vec3 center = new Vec3(body.getCenter().x, body.minY, body.getCenter().z);
        BlockPos supportPos = BlockPos.containing(center.add(0, -1.0e-5, 0));
        var chunk = new ChunkPos(supportPos);
        var loaded = level.getChunkSource().getChunkNow(chunk.x, chunk.z);
        if (loaded == null || !level.isInWorldBounds(supportPos)) return false;
        var state = loaded.getBlockState(supportPos);
        if (usePoint(supportPos, state) != use) return false;
        var contact = state.getCollisionShape(level, supportPos).clip(
                center.add(0, .001, 0), center.add(0, -.001, 0), supportPos);
        return contact != null && contact.getDirection() == Direction.UP
                && Math.abs(contact.getLocation().y - center.y) < 1.0e-5;
    }
}
