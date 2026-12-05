package com.github.giannigr.racmc.gameplay.collision.mixin;

import com.github.giannigr.racmc.gameplay.collision.TrianglePlacement;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockItem.class)
abstract class BlockItemTrianglePlacementMixin {
    @WrapOperation(method = "place", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/BlockItem;placeBlock(Lnet/minecraft/world/item/context/BlockPlaceContext;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean racmc$checkPlacedShape(BlockItem item, BlockPlaceContext context, BlockState state, Operation<Boolean> original) {
        return TrianglePlacement.allows(context, state) && original.call(item, context, state);
    }
}
