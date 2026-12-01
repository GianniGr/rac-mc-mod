package com.github.giannigr.racmc.client.mixin;

import com.github.giannigr.racmc.client.render.Rac1AmmoDropRender;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ItemEntityRenderer.class)
abstract class AmmoItemEntityRendererMixin {
    @Unique
    private static final String RACMC_RENDER_MULTIPLE = "renderMultipleFromCount(Lnet/minecraft/client/renderer/entity/ItemRenderer;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;"
            + "ILnet/minecraft/world/item/ItemStack;Lnet/minecraft/client/resources/model/BakedModel;"
            + "ZLnet/minecraft/util/RandomSource;)V";

    @WrapOperation(
            method = "render(Lnet/minecraft/world/entity/item/ItemEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/entity/ItemEntityRenderer;" + RACMC_RENDER_MULTIPLE))
    private void racmc$renderDroppedAmmo(ItemRenderer renderer, PoseStack poses, MultiBufferSource buffer,
                                         int light, ItemStack stack, BakedModel model, boolean gui3d,
                                         RandomSource random, Operation<Void> original) {
        Rac1AmmoDropRender.drawDroppedStack(stack,
                () -> original.call(renderer, poses, buffer, light, stack, model, gui3d, random));
    }

    @ModifyExpressionValue(
            method = RACMC_RENDER_MULTIPLE,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/entity/ItemEntityRenderer;getRenderedAmount(I)I"))
    private static int racmc$ammoModelCopies(int vanillaCopies, @Local(argsOnly = true) ItemStack stack) {
        return Rac1AmmoDropRender.modelCopies(stack, vanillaCopies);
    }
}
