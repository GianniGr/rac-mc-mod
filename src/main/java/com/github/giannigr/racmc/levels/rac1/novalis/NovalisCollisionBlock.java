package com.github.giannigr.racmc.levels.rac1.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/** One native block-state palette, synchronized as ordinary chunk data. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisCollisionBlock extends Block {
    private static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "novalis_route_collision");
    private static final IntegerProperty PIECE =
            IntegerProperty.create("piece", 0, NovalisRoomLayout.PIECES.size() - 1);
    private static final MapCodec<NovalisCollisionBlock> CODEC = simpleCodec(NovalisCollisionBlock::new);

    NovalisCollisionBlock(Properties properties) {
        super(properties);
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.BLOCK, ID, () -> new NovalisCollisionBlock(BlockBehaviour.Properties.of()
                .noOcclusion().strength(-1, 3_600_000).noLootTable().pushReaction(PushReaction.BLOCK)
                .isSuffocating((state, level, pos) -> false).isViewBlocking((state, level, pos) -> false)));
    }

    static NovalisCollisionBlock registeredBlock() {
        return BuiltInRegistries.BLOCK.get(ID) instanceof NovalisCollisionBlock block ? block : null;
    }

    BlockState stateFor(int piece) {
        return defaultBlockState().setValue(PIECE, piece);
    }

    @Override
    protected MapCodec<NovalisCollisionBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PIECE);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos,
                                           CollisionContext context) {
        return NovalisRoomLayout.PIECES.get(state.getValue(PIECE)).collision();
    }

    @Override
    protected VoxelShape getVisualShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return getCollisionShape(state, level, pos, context);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        var pad = NovalisRoomLayout.PIECES.get(state.getValue(PIECE)).pad();
        return level instanceof Level world && world.dimension().equals(NovalisGoldRoom.LEVEL)
                ? NovalisGoldCaseGeometry.outline(pos, state, pad) : pad;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                               InteractionHand hand, BlockHitResult hit) {
        if (!NovalisGoldRoom.LEVEL.equals(level.dimension()) || hand != InteractionHand.MAIN_HAND
                || !NovalisGoldCaseGeometry.hasCase(pos, state)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (player instanceof ServerPlayer buyer) {
            NovalisGoldCaseSale.open(buyer, hit);
        } else if (level.isClientSide) {
            var target = NovalisGoldCaseGeometry.firstHit(level, player);
            if (target != null && target.hit().getBlockPos().equals(pos)) {
                NovalisGoldCaseNetwork.used(player, target);
            }
        }
        return ItemInteractionResult.CONSUME;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        Integer piece = NovalisRoomLayout.cells(level).get(pos);
        if (!level.dimension().equals(NovalisGoldRoom.LEVEL) || piece == null || state != stateFor(piece)
                || NovalisRoomLayout.PIECES.get(piece).pad().isEmpty()) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            NovalisRoomVisit.Result result = NovalisRoomVisit.useGoldRoomPad(serverPlayer, pos, state);
            if (result != NovalisRoomVisit.Result.OK) {
                serverPlayer.displayClientMessage(Component.literal(result.message), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
