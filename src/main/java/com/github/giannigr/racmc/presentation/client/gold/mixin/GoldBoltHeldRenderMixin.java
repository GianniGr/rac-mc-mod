package com.github.giannigr.racmc.presentation.client.gold.mixin;

import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldBoltPlayerRendering;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandLayer.class)
abstract class GoldBoltHeldRenderMixin {
    @Inject(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/world/entity/LivingEntity;FFFFFF)V",
            at = @At("HEAD"), cancellable = true)
    private void racmc$skipStowedHands(PoseStack poses, MultiBufferSource buffers, int light,
                                      LivingEntity entity, float swing, float speed, float partial,
                                      float age, float yaw, float pitch, CallbackInfo callback) {
        if (Rac1GoldBoltPlayerRendering.heldScale(entity) <= .02f) callback.cancel();
    }

    @WrapOperation(method = "renderArmWithItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ItemInHandRenderer;renderItem(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private void racmc$stowHeldItem(ItemInHandRenderer renderer, LivingEntity entity, ItemStack stack,
                                   ItemDisplayContext display, boolean left, PoseStack poses,
                                   MultiBufferSource buffers, int light, Operation<Void> draw) {
        float scale = Rac1GoldBoltPlayerRendering.heldScale(entity);
        if (scale >= 1) {
            draw.call(renderer, entity, stack, display, left, poses, buffers, light);
            return;
        }
        poses.pushPose();
        try {
            poses.scale(scale, scale, scale);
            draw.call(renderer, entity, stack, display, left, poses, buffers, light);
        } finally {
            poses.popPose();
        }
    }
}
