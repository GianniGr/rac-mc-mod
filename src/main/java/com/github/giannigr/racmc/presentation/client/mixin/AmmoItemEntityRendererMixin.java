package com.github.giannigr.racmc.presentation.client.mixin;

import com.github.giannigr.racmc.presentation.client.render.Rac1AmmoDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1AmmoDropRender;
import com.github.giannigr.racmc.gameplay.loot.Rac1AmmoPresentationNetwork.Art;
import com.github.giannigr.racmc.gameplay.loot.Rac1CrateAmmoDrop;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemEntityRenderer.class)
abstract class AmmoItemEntityRendererMixin extends EntityRenderer<ItemEntity> {
    @Unique
    private static final String RACMC_RENDER_MULTIPLE = "renderMultipleFromCount(Lnet/minecraft/client/renderer/entity/ItemRenderer;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;"
            + "ILnet/minecraft/world/item/ItemStack;Lnet/minecraft/client/resources/model/BakedModel;"
            + "ZLnet/minecraft/util/RandomSource;)V";

    protected AmmoItemEntityRendererMixin(EntityRendererProvider.Context context) {
        super(context);
    }

    @Inject(method = "render(Lnet/minecraft/world/entity/item/ItemEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lnet/minecraft/client/renderer/MultiBufferSource;I)V", at = @At("HEAD"), cancellable = true)
    private void racmc$renderCrateAmmo(ItemEntity item, float yaw, float partialTick, PoseStack poses,
                                      MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (!Rac1CrateAmmoDrop.isMarked(item)) return;
        var art = Art.of(item.getItem());
        if (art == null) return;
        var drawing = Rac1AmmoDrawing.forArt(art);
        drawing.drawWorld(poses, buffers, drawing.currentMedia(), light, 1f);
        super.render(item, yaw, partialTick, poses, buffers, light);
        ci.cancel();
    }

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
