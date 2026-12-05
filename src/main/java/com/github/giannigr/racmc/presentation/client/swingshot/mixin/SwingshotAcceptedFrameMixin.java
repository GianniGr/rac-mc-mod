package com.github.giannigr.racmc.presentation.client.swingshot.mixin;

import com.github.giannigr.racmc.presentation.client.swingshot.SwingshotPresentationRegistration;
import com.github.giannigr.racmc.presentation.client.swingshot.SwingshotView;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotFrame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = SwingshotView.class, remap = false)
abstract class SwingshotAcceptedFrameMixin {
    // The pinned receiver's other returns are its identity/order rejections.
    @Inject(method = "accept", at = @At("TAIL"), remap = false)
    private static void racmc$observeAccepted(SwingshotFrame frame, CallbackInfo callback) {
        SwingshotPresentationRegistration.onAcceptedFrame(frame);
    }
}
