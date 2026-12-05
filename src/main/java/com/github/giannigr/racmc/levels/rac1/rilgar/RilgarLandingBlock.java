package com.github.giannigr.racmc.levels.rac1.rilgar;

import com.github.giannigr.racmc.RacMcConstants;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/** The thin marked plate keeps the exact first-visit height on a solid native dock. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class RilgarLandingBlock extends Block {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID,
            "rilgar_landing");
    private static final MapCodec<RilgarLandingBlock> CODEC = simpleCodec(RilgarLandingBlock::new);
    private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, (RilgarCity.LANDING.y - 55) * 16, 16);

    private RilgarLandingBlock(Properties properties) {
        super(properties);
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.BLOCK, ID, () -> new RilgarLandingBlock(Properties.of().noOcclusion()
                .strength(3, 6).noLootTable()));
    }

    static BlockState plateState() {
        return BuiltInRegistries.BLOCK.getOptional(ID).orElseThrow().defaultBlockState();
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }
}
