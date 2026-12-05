package com.github.giannigr.racmc.presentation.client.visibomb.mixin;

import com.github.giannigr.racmc.presentation.client.visibomb.VisibombClient;
import net.minecraft.client.renderer.ItemInHandRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandRenderer.class)
abstract class VisibombHandMixin {
    @Inject(method = "renderHandsWithItems", at = @At("HEAD"), cancellable = true)
    private void racmc$hideVisibombPilotHands(CallbackInfo ci) {
        if (VisibombClient.following()) ci.cancel();
    }
}
