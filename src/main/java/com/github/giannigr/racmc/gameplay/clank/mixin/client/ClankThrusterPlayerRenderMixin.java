package com.github.giannigr.racmc.gameplay.clank.mixin.client;

import com.github.giannigr.racmc.presentation.client.clank.Rac1ClankThrusterRender;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
abstract class ClankThrusterPlayerRenderMixin {
    @WrapMethod(method="render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V")
    private void racmc$thrusterPoseScope(LivingEntity actor,float yaw,float partial,PoseStack poses,
            MultiBufferSource buffers,int light,Operation<Void> original) {
        Rac1ClankThrusterRender.renderScope(actor,((LivingEntityRenderer<?,?>)(Object)this).getModel(),
                ()->original.call(actor,yaw,partial,poses,buffers,light));
    }

    @Inject(method="render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at=@At(value="INVOKE",shift=At.Shift.AFTER,
                    target="Lnet/minecraft/client/model/EntityModel;setupAnim(Lnet/minecraft/world/entity/Entity;FFFFF)V"))
    private void racmc$thrusterAfterSetup(LivingEntity actor,float yaw,float partial,PoseStack poses,
            MultiBufferSource buffers,int light,CallbackInfo ci) {
        Rac1ClankThrusterRender.afterSetup(actor,((LivingEntityRenderer<?,?>)(Object)this).getModel(),partial);
    }
}
