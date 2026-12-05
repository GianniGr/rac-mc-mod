package com.github.giannigr.racmc.levels.rac1.novalis.terrain;

import com.github.giannigr.racmc.RacMcConstants;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.jetbrains.annotations.Nullable;

/** Exterior terrain volumes with identical native movement, picking, and camera shapes. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisTerrainBlock extends Block implements SimpleWaterloggedBlock {
    public static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "novalis_terrain_support");
    private static final MapCodec<NovalisTerrainBlock> CODEC = simpleCodec(NovalisTerrainBlock::new);
    private static final EnumProperty<Piece> PIECE = EnumProperty.create("piece", Piece.class);
    private static final BooleanProperty TRANSITION = BooleanProperty.create("transition");
    private static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;

    private NovalisTerrainBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(PIECE, Piece.FULL).setValue(TRANSITION, false)
                .setValue(WATERLOGGED, false));
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.BLOCK, ID, () -> new NovalisTerrainBlock(BlockBehaviour.Properties.of()
                .noOcclusion().strength(-1, 3_600_000).noLootTable().pushReaction(PushReaction.BLOCK)
                .isSuffocating((state, level, pos) -> false).isViewBlocking((state, level, pos) -> false)));
    }

    static NovalisTerrainBlock registered() {
        return (NovalisTerrainBlock) BuiltInRegistries.BLOCK.getOptional(ID).orElseThrow();
    }

    BlockState piece(int low, int high, boolean transition, boolean wet) {
        return defaultBlockState().setValue(PIECE, Piece.BY_HEIGHT[low][high]).setValue(TRANSITION, transition)
                .setValue(WATERLOGGED, wet && (low != 0 || high != 4));
    }

    /** Shared native dry floor, wall or ceiling piece. The local scene may cover art-backed surfaces. */
    public static BlockState dryPiece(int low, int high, boolean covered) {
        return registered().piece(low, high, !covered, false);
    }

    BlockState fittedFloorCap(int eighths) {
        return defaultBlockState().setValue(PIECE, switch (eighths) {
            case 1 -> Piece.BOTTOM_EIGHTH;
            case 5 -> Piece.BOTTOM_FIVE_EIGHTHS;
            default -> throw new IllegalArgumentException("Unregistered Novalis floor cap: " + eighths);
        });
    }

    /** Authored appearance flag. It makes no claim about which imported faces are drawn in a frame. */
    public static boolean hasRetailSurface(BlockState state) {
        return state.getBlock() instanceof NovalisTerrainBlock && !state.getValue(TRANSITION);
    }

    @Override
    protected MapCodec<NovalisTerrainBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PIECE, TRANSITION, WATERLOGGED);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(PIECE).shape;
    }

    @Override
    protected VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return getShape(state, level, pos, context);
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    public boolean canPlaceLiquid(@Nullable Player player, BlockGetter level, BlockPos pos, BlockState state,
                                  Fluid fluid) {
        return state.getValue(PIECE) != Piece.FULL
                && SimpleWaterloggedBlock.super.canPlaceLiquid(player, level, pos, state, fluid);
    }

    @Override
    public boolean placeLiquid(LevelAccessor level, BlockPos pos, BlockState state, FluidState fluid) {
        return state.getValue(PIECE) != Piece.FULL
                && SimpleWaterloggedBlock.super.placeLiquid(level, pos, state, fluid);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor, LevelAccessor level,
                                     BlockPos pos, BlockPos neighborPos) {
        if (state.getValue(WATERLOGGED)) {
            level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        }
        return super.updateShape(state, direction, neighbor, level, pos, neighborPos);
    }

    private enum Piece implements StringRepresentable {
        FULL("full", 0, 4), BOTTOM_1("bottom_1", 0, 1), BOTTOM_2("bottom_2", 0, 2),
        BOTTOM_3("bottom_3", 0, 3), TOP_1("top_1", 3, 4), TOP_2("top_2", 2, 4),
        TOP_3("top_3", 1, 4), MID_1("mid_1", 1, 2), MID_2("mid_2", 1, 3), MID_3("mid_3", 2, 3),
        BOTTOM_EIGHTH("bottom_eighth", 2), BOTTOM_FIVE_EIGHTHS("bottom_five_eighths", 10);

        private static final Piece[][] BY_HEIGHT = new Piece[4][5];
        static {
            for (var piece : values()) {
                if (piece.low >= 0) {
                    BY_HEIGHT[piece.low][piece.high] = piece;
                }
            }
        }

        private final String name;
        private final int low;
        private final int high;
        private final VoxelShape shape;

        Piece(String name, int low, int high) {
            this(name, low, high, box(0, low * 4, 0, 16, high * 4, 16));
        }

        Piece(String name, int heightInPixels) {
            this(name, -1, -1, box(0, 0, 0, 16, heightInPixels, 16));
        }

        Piece(String name, int low, int high, VoxelShape shape) {
            this.name = name;
            this.low = low;
            this.high = high;
            this.shape = shape;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }
}
