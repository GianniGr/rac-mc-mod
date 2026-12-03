package com.github.giannigr.racmc.swingshot;

import com.github.giannigr.racmc.aridia.AridiaVersaTargets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

/** Server-thread, loaded-only lookup of native Versa-Targets. Selection and line of sight belong to the gadget. */
public final class SwingshotTargets {
    public static final double MAX_QUERY_RADIUS = 30.0;

    private SwingshotTargets() {}

    public static List<SwingshotTarget> loadedIn(ServerLevel level, Vec3 origin, double radius) {
        if (!Double.isFinite(radius) || radius < 0 || radius > MAX_QUERY_RADIUS
                || !(Math.abs(origin.x) <= Level.MAX_LEVEL_SIZE && Math.abs(origin.z) <= Level.MAX_LEVEL_SIZE)
                || !(origin.y + radius >= level.getMinBuildHeight() && origin.y - radius < level.getMaxBuildHeight())) {
            return List.of();
        }
        BlockPos min = BlockPos.containing(origin.add(-radius, -radius, -radius));
        BlockPos max = BlockPos.containing(origin.add(radius, radius, radius));
        double radiusSquared = radius * radius;
        var targets = new ArrayList<SwingshotTarget>();
        for (int x = SectionPos.blockToSectionCoord(min.getX()); x <= SectionPos.blockToSectionCoord(max.getX()); x++) {
            for (int z = SectionPos.blockToSectionCoord(min.getZ()); z <= SectionPos.blockToSectionCoord(max.getZ()); z++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                // Include pending native block-entity tags, without promoting any unrelated entities.
                for (BlockPos pos : chunk.getBlockEntitiesPos()) {
                    if (pos.getX() < min.getX() || pos.getX() > max.getX()
                            || pos.getY() < min.getY() || pos.getY() > max.getY()
                            || pos.getZ() < min.getZ() || pos.getZ() > max.getZ()) continue;
                    if (SwingshotTargetBlockEntity.anchorAt(pos).distanceToSqr(origin) > radiusSquared) continue;
                    SwingshotTarget target = read(level, chunk, pos);
                    if (target != null) targets.add(target);
                }
            }
        }
        AridiaVersaTargets.loaded(level, origin, radiusSquared).forEach(targets::add);
        targets.sort(Comparator.comparing(target -> target.identity().pos()));
        return List.copyOf(targets);
    }

    public static Optional<SwingshotTarget> resolve(ServerLevel level, SwingshotTarget.Identity identity) {
        BlockPos pos = identity.pos();
        if (!level.dimension().equals(identity.dimension()) || !level.isInWorldBounds(pos)) return Optional.empty();
        LevelChunk chunk = level.getChunkSource().getChunkNow(
                SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
        if (chunk == null) return Optional.empty();
        SwingshotTarget target = read(level, chunk, pos);
        return target != null && target.identity().equals(identity)
                ? Optional.of(target) : AridiaVersaTargets.resolve(level, identity);
    }

    private static SwingshotTarget read(ServerLevel level, LevelChunk chunk, BlockPos pos) {
        if (!(chunk.getBlockState(pos).getBlock() instanceof SwingshotTargetBlock block)
                || !(chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK)
                        instanceof SwingshotTargetBlockEntity target)
                || target.isRemoved() || target.getBlockState().getBlock() != block) return null;
        return new SwingshotTarget(new SwingshotTarget.Identity(level.dimension(), pos, target.placement()),
                target.kind(), target.anchor());
    }
}
