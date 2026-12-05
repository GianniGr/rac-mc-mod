package com.github.giannigr.racmc.gameplay.swingshot;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.content.block.RacMcBlocks;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Optional native fixture for pull, release, reattach and obstruction checks. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class SwingshotTestCourse {
    static final BlockPos MIN = new BlockPos(-10, -6, -4);
    static final BlockPos MAX = new BlockPos(39, 10, 9);
    static final BlockPos PULL = new BlockPos(10, 4, 0);
    static final BlockPos SWING_A = new BlockPos(19, 8, 0);
    static final BlockPos SWING_B = new BlockPos(29, 8, 0);
    static final BlockPos BLOCKED = new BlockPos(0, 3, 8);

    private SwingshotTestCourse() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("racmc_swingshot_course")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("install")
                        .then(Commands.argument("start", BlockPosArgument.blockPos())
                                .executes(context -> {
                                    var source = context.getSource();
                                    BlockPos start = BlockPosArgument.getBlockPos(context, "start");
                                    if (!install(source.getLevel(), start)) {
                                        source.sendFailure(Component.literal(
                                                "Swingshot course needs an empty, unoccupied, fully loaded site within the world border."));
                                        return 0;
                                    }
                                    source.sendSuccess(() -> Component.literal(
                                            "Swingshot course ready. Start at " + start.toShortString() + "; face east for the pull."), false);
                                    return 1;
                                }))));
    }

    static boolean install(ServerLevel level, BlockPos start) {
        if (!level.isInWorldBounds(start) || level.captureBlockSnapshots || level.restoringBlockSnapshots) return false;
        BlockPos min = start.offset(MIN);
        BlockPos max = start.offset(MAX);
        var border = level.getWorldBorder();
        if (!level.isInWorldBounds(min) || !level.isInWorldBounds(max)
                || !border.isWithinBounds(min) || !border.isWithinBounds(max)
                || !ChunkPos.rangeClosed(new ChunkPos(min), new ChunkPos(max))
                        .allMatch(chunk -> level.getChunkSource().getChunkNow(chunk.x, chunk.z) != null)
                || !level.getEntities((Entity) null,
                        new AABB(Vec3.atLowerCornerOf(min), Vec3.atLowerCornerOf(max.offset(1, 1, 1)))).isEmpty()) {
            return false;
        }

        var layout = layout();
        // Check the whole flight corridor before writing any blocks, including the air it needs.
        // A retry can fill missing course cells without replacing intact targets or their identities.
        for (BlockPos pos : BlockPos.betweenClosed(MIN, MAX)) {
            BlockState current = level.getBlockState(start.offset(pos));
            if (!current.isAir() && current != layout.get(pos)) return false;
        }
        for (var entry : layout.entrySet()) {
            BlockPos pos = start.offset(entry.getKey());
            BlockState expected = entry.getValue();
            BlockState current = level.getBlockState(pos);
            if (current != expected && (!current.isAir()
                    || !level.setBlock(pos, expected, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE))) {
                return false;
            }
        }
        return true;
    }

    private static Map<BlockPos, BlockState> layout() {
        var cells = new LinkedHashMap<BlockPos, BlockState>();
        // Hay reduces the fall on a missed release; the west steps return to the start.
        fill(cells, -10, -6, -4, 39, -6, 9, Blocks.HAY_BLOCK);
        for (int step = 0; step < 5; step++) {
            fill(cells, step - 8, step - 5, -1, step - 8, step - 5, 1, Blocks.POLISHED_ANDESITE);
        }
        fill(cells, -3, -1, -2, 2, -1, 2, Blocks.POLISHED_ANDESITE);
        fill(cells, 8, 1, -2, 14, 1, 2, Blocks.CYAN_CONCRETE);
        fill(cells, 32, 1, -3, 39, 1, 3, Blocks.LIME_CONCRETE);
        fill(cells, -3, -1, 4, 3, 5, 4, Blocks.DEEPSLATE_BRICKS);
        cells.put(PULL, RacMcBlocks.SWINGSHOT_PULL_TARGET.get().defaultBlockState());
        cells.put(BLOCKED, RacMcBlocks.SWINGSHOT_PULL_TARGET.get().defaultBlockState());
        cells.put(SWING_A, RacMcBlocks.SWINGSHOT_SWING_TARGET.get().defaultBlockState());
        cells.put(SWING_B, RacMcBlocks.SWINGSHOT_SWING_TARGET.get().defaultBlockState());
        return cells;
    }

    private static void fill(Map<BlockPos, BlockState> cells, int x0, int y0, int z0, int x1, int y1, int z1,
                             Block block) {
        for (BlockPos pos : BlockPos.betweenClosed(x0, y0, z0, x1, y1, z1)) {
            cells.put(pos.immutable(), block.defaultBlockState());
        }
    }
}
