package com.github.giannigr.racmc.gameplay.swingshot;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Floating, pickable placement marker. It offers no physical support and does not obstruct the hook. */
public final class SwingshotTargetBlock extends BaseEntityBlock {
    private static final MapCodec<SwingshotTargetBlock> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(StringRepresentable.fromEnum(SwingshotTarget.Kind::values).fieldOf("kind")
                            .forGetter(SwingshotTargetBlock::kind), propertiesCodec())
                    .apply(instance, SwingshotTargetBlock::new));
    private static final VoxelShape OUTLINE = box(3, 3, 3, 13, 13, 13);

    private final SwingshotTarget.Kind kind;

    public SwingshotTargetBlock(SwingshotTarget.Kind kind, Properties properties) {
        super(properties);
        this.kind = kind;
    }

    public static Properties targetProperties() {
        return Properties.of().noCollission().noOcclusion().noLootTable().strength(-1, 3_600_000)
                .sound(SoundType.METAL).lightLevel(state -> 7).pushReaction(PushReaction.BLOCK);
    }

    public SwingshotTarget.Kind kind() {
        return kind;
    }

    @Override
    protected MapCodec<SwingshotTargetBlock> codec() {
        return CODEC;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return OUTLINE;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Player player = context.getPlayer();
        return player != null && player.isCreative() && context.getLevel().getBlockState(context.getClickedPos()).isAir()
                ? defaultBlockState() : null;
    }

    @Override
    public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, Player player,
                                       boolean willHarvest, FluidState fluid) {
        return player.isCreative() && super.onDestroyedByPlayer(state, level, pos, player, willHarvest, fluid);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SwingshotTargetBlockEntity(pos, state);
    }
}
