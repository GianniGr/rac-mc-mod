package com.github.giannigr.racmc.gameplay.collision;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Opt-in obstruction rays. Picking and block use continue to call vanilla directly. */
public final class TriangleRays {
    private static final double VANILLA_TIE_DISTANCE = 1e-6;

    private TriangleRays() {}

    /**
     * Returns the original kind of vanilla hit (including fluid or miss), or a {@link MeshHit}.
     * The caller supplies the block and fluid modes and must handle mesh identity before any
     * block interaction. A real hit wins within {@code 1e-6} blocks.
     */
    public static HitResult clip(Level level, ClipContext context) {
        var mesh = LevelTriangleMeshes.get(level);
        if (mesh.isEmpty()) return level.clip(context);

        return nearest(clipLoadedBlocks(level, context), context, mesh.get().clip(context.getFrom(), context.getTo()).orElse(null));
    }

    /** A route consumer can distinguish an unavailable moving view from a clear ray. */
    public static Optional<HitResult> clipAccepted(Level level, ClipContext context) {
        return MovingTriangleViews.ray(level, context.getFrom(), context.getTo())
                .map(ray -> nearest(clipLoadedBlocks(level, context), context, ray.hit().orElse(null)));
    }

    private static HitResult nearest(BlockHitResult vanilla, ClipContext context, @Nullable TriangleMesh.RayHit triangle) {
        var from = context.getFrom();
        if (triangle == null || vanilla.getType() != HitResult.Type.MISS
                && from.distanceTo(vanilla.getLocation()) <= from.distanceTo(triangle.point()) + VANILLA_TIE_DISTANCE) {
            return vanilla;
        }
        return new MeshHit(triangle);
    }

    public static BlockHitResult clipLoadedBlocks(Level level, ClipContext context) {
        return new LoadedBlocks(level).clip(context);
    }

    public static boolean misses(HitResult result) {
        return result.getType() == HitResult.Type.MISS;
    }

    /** A real, non-miss vanilla result at the requested block. */
    public static boolean hitsBlock(HitResult result, @Nullable BlockPos pos) {
        return result instanceof BlockHitResult block && !misses(block) && block.getBlockPos().equals(pos);
    }

    public static Vec3 normal(HitResult surface) {
        if (surface instanceof MeshHit mesh) return mesh.triangle().normal();
        return Vec3.atLowerCornerOf(((BlockHitResult) surface).getDirection().getNormal());
    }

    public static BlockHitResult vanillaMiss(ClipContext context) {
        Vec3 to = context.getTo();
        Vec3 back = context.getFrom().subtract(to);
        return BlockHitResult.miss(to, Direction.getNearest(back.x, back.y, back.z), BlockPos.containing(to));
    }

    /** The native enum has no terrain-only kind; this is a solid hit with no block position. */
    public static final class MeshHit extends HitResult {
        private final TriangleMesh.RayHit triangle;

        private MeshHit(TriangleMesh.RayHit triangle) {
            super(triangle.point());
            this.triangle = triangle;
        }

        public TriangleMesh.RayHit triangle() {
            return triangle;
        }

        @Override public Type getType() {
            return Type.BLOCK;
        }
    }

    /** Runs the native block/fluid shape traversal using only already available chunks. */
    private record LoadedBlocks(Level level) implements BlockGetter {
        private @Nullable BlockGetter chunk(BlockPos pos) {
            return level.isOutsideBuildHeight(pos) ? null : level.getChunkForCollisions(
                    SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
        }

        @Override public BlockState getBlockState(BlockPos pos) {
            var chunk = chunk(pos);
            return chunk == null ? Blocks.VOID_AIR.defaultBlockState() : chunk.getBlockState(pos);
        }

        @Override public FluidState getFluidState(BlockPos pos) {
            var chunk = chunk(pos);
            return chunk == null ? Fluids.EMPTY.defaultFluidState() : chunk.getFluidState(pos);
        }

        @Override public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
            var chunk = chunk(pos);
            return chunk == null ? null : chunk.getBlockEntity(pos);
        }

        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
    }
}
