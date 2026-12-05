package com.github.giannigr.racmc.levels.rac1.novalis;

import java.util.ArrayList;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Reconciles only current states, air and exact lane states at their original coordinates. */
final class NovalisRoomInstallation {
    private NovalisRoomInstallation() {}

    static boolean ready(NovalisCollisionBlock block, Predicate<ChunkPos> loaded,
                         Function<BlockPos, BlockState> read) {
        return ready(block, loaded, read, NovalisRoomLayout.CELLS);
    }

    static boolean ready(NovalisCollisionBlock block, Predicate<ChunkPos> loaded,
                         Function<BlockPos, BlockState> read, Map<BlockPos, Integer> cells) {
        return NovalisRoomLayout.CHUNKS.stream().allMatch(loaded)
                && cells.entrySet().stream().allMatch(entry ->
                        matches(read.apply(entry.getKey()), expected(block, entry.getValue())));
    }

    static boolean install(NovalisCollisionBlock block, Predicate<ChunkPos> loaded,
                           Function<BlockPos, BlockState> read, BiPredicate<BlockPos, BlockState> write) {
        if (!NovalisRoomLayout.CHUNKS.stream().allMatch(loaded)) {
            return false;
        }
        var changes = new ArrayList<Change>();
        for (var entry : NovalisRoomLayout.CELLS.entrySet()) {
            BlockPos pos = entry.getKey();
            BlockState actual = read.apply(pos);
            BlockState target = expected(block, entry.getValue());
            if (matches(actual, target)) {
                continue;
            }
            Integer legacy = NovalisRoomLayout.LEGACY_CELLS.get(pos);
            if (!actual.isAir() && (legacy == null || actual != expected(block, legacy))) {
                return false;
            }
            changes.add(new Change(pos, actual, target));
        }
        for (Change change : changes) {
            if (!loaded.test(new ChunkPos(change.pos)) || read.apply(change.pos) != change.before
                    || !write.test(change.pos, change.after)) {
                // This may leave a mix of old and new states. None is admitted before full revalidation.
                return false;
            }
        }
        return ready(block, loaded, read);
    }

    static BlockState expected(NovalisCollisionBlock block, int piece) {
        return NovalisRoomLayout.PIECES.get(piece).collision().isEmpty()
                ? Blocks.AIR.defaultBlockState() : block.stateFor(piece);
    }

    private static boolean matches(BlockState actual, BlockState target) {
        return actual == target || target.isAir() && actual.isAir();
    }

    private record Change(BlockPos pos, BlockState before, BlockState after) {}
}
