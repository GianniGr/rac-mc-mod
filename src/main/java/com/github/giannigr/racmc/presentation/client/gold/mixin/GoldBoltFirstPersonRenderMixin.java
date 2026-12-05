package com.github.giannigr.racmc.presentation.client.gold.mixin;

import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldBoltPlayerRendering;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ItemInHandRenderer.class)
abstract class GoldBoltFirstPersonRenderMixin {
    @WrapMethod(method = "renderHandsWithItems")
    private void racmc$stowFirstPersonHands(float partial, PoseStack poses, MultiBufferSource.BufferSource buffers,
                                           LocalPlayer player, int light, Operation<Void> draw) {
        Rac1GoldBoltPlayerRendering.firstPersonHands(player, partial, poses, buffers, light, draw);
    }
}
