package com.github.giannigr.racmc.levels.rac1.rilgar;

import com.github.giannigr.racmc.RacMcConstants;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Generated native course solid, including banks, ramp risers, and supported hazards. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class RilgarTrackBlock extends Block {
    public static final ResourceLocation ID =
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "rilgar_track");
    private static final MapCodec<RilgarTrackBlock> CODEC = simpleCodec(RilgarTrackBlock::new);

    private RilgarTrackBlock(Properties properties) {
        super(properties);
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.BLOCK, ID, () -> new RilgarTrackBlock(BlockBehaviour.Properties.of()
                .dynamicShape().noOcclusion().strength(-1, 3_600_000).noLootTable().pushReaction(PushReaction.BLOCK)
                .isSuffocating((state, level, pos) -> false).isViewBlocking((state, level, pos) -> false)));
    }

    static BlockState trackState() {
        return BuiltInRegistries.BLOCK.getOptional(ID).orElseThrow().defaultBlockState();
    }

    public static VoxelShape authoredShape(BlockPos pos) {
        return RilgarTrackLayout.GEOMETRY.shape(pos);
    }

    @Override
    protected MapCodec<RilgarTrackBlock> codec() {
        return CODEC;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return authoredShape(pos);
    }
}
