package com.github.giannigr.racmc.presentation.client.gold.mixin;

import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldBoltPlayerRendering;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
abstract class GoldBoltLivingRenderMixin {
    @Unique private static final String RACMC_RENDER =
            "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";

    @WrapMethod(method = RACMC_RENDER)
    private void racmc$goldPoseScope(LivingEntity actor, float yaw, float partial, PoseStack poses,
                                    MultiBufferSource buffers, int light, Operation<Void> nativeRender) {
        Rac1GoldBoltPlayerRendering.render(actor, ((LivingEntityRenderer<?, ?>) (Object) this).getModel(),
                yaw, partial, poses, buffers, light, nativeRender);
    }

    @ModifyArg(method = RACMC_RENDER, index = 3, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;setupRotations(Lnet/minecraft/world/entity/LivingEntity;Lcom/mojang/blaze3d/vertex/PoseStack;FFFF)V"))
    private float racmc$goldBodyYaw(float bodyYaw) {
        return Rac1GoldBoltPlayerRendering.bodyYaw(bodyYaw);
    }

    // At the first instruction after vanilla setup and the existing post-setup action hooks.
    @Inject(method = RACMC_RENDER, at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/Minecraft;getInstance()Lnet/minecraft/client/Minecraft;"))
    private void racmc$goldAfterSetup(LivingEntity actor, float yaw, float partial, PoseStack poses,
                                     MultiBufferSource buffers, int light, CallbackInfo callback) {
        Rac1GoldBoltPlayerRendering.apply(actor);
    }
}
