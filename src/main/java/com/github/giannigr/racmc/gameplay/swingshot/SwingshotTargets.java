package com.github.giannigr.racmc.gameplay.swingshot;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

/** Server-thread, loaded-only lookup of native and admitted authored Versa-Targets. */
public final class SwingshotTargets {
    public static final double MAX_QUERY_RADIUS = 30.0;

    private record Authored(TriangleMesh mesh, List<SwingshotTarget> targets) {}
    private static final Map<Level, Authored> AUTHORED = new WeakHashMap<>();

    private SwingshotTargets() {}

    /** Called with the placement input for the admitted profile, after its mesh is attached. */
    public static synchronized void attach(Level level, TriangleMesh mesh, AuthoredVersaTargets placements) {
        if (!level.dimension().equals(placements.profile().level())
                || LevelTriangleMeshes.get(level).orElse(null) != mesh) {
            throw new IllegalArgumentException("Versa-Targets require the admitted level geometry");
        }
        AUTHORED.put(level, new Authored(mesh, placements.targets()));
    }

    /** Client and server see authored anchors only for the exact attached, still-admitted level. */
    public static synchronized List<SwingshotTarget> authoredIn(Level level) {
        var binding = AUTHORED.get(level);
        return binding != null && LevelTriangleMeshes.get(level).orElse(null) == binding.mesh()
                ? binding.targets() : List.of();
    }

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
        authored(level).filter(target -> target.anchor().distanceToSqr(origin) <= radiusSquared)
                .filter(target -> loadedChunk(level, target.identity().pos()) != null)
                .forEach(targets::add);
        targets.sort(Comparator.comparing(target -> target.identity().pos()));
        return List.copyOf(targets);
    }

    public static Optional<SwingshotTarget> resolve(ServerLevel level, SwingshotTarget.Identity identity) {
        BlockPos pos = identity.pos();
        if (!level.dimension().equals(identity.dimension()) || !level.isInWorldBounds(pos)) return Optional.empty();
        LevelChunk chunk = loadedChunk(level, pos);
        if (chunk == null) return Optional.empty();
        SwingshotTarget target = read(level, chunk, pos);
        if (target != null && target.identity().equals(identity)) return Optional.of(target);
        return authored(level).filter(candidate -> candidate.identity().equals(identity)).findFirst();
    }

    private static Stream<SwingshotTarget> authored(ServerLevel level) {
        return authoredIn(level).stream().filter(target -> {
            var identity = target.identity();
            return level.dimension().equals(identity.dimension()) && level.isInWorldBounds(identity.pos())
                    && SwingshotFrame.validPoint(target.anchor())
                    && identity.pos().equals(BlockPos.containing(target.anchor()));
        });
    }

    private static LevelChunk loadedChunk(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(
                SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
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
