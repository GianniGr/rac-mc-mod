package com.github.giannigr.racmc.presentation.client.swingshot.mixin;

import com.github.giannigr.racmc.gameplay.swingshot.SwingshotFrame;
import com.github.giannigr.racmc.presentation.client.swingshot.SwingshotCamera;
import com.github.giannigr.racmc.presentation.client.swingshot.SwingshotPresentationRegistration;
import com.github.giannigr.racmc.presentation.client.swingshot.SwingshotView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = SwingshotView.class, remap = false)
abstract class SwingshotAcceptedFrameMixin {
    @Inject(method = "accept", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;setPos(Lnet/minecraft/world/phys/Vec3;)V"), remap = false)
    private static void racmc$beforeOwnerCheckpoint(SwingshotFrame frame, CallbackInfo callback) {
        SwingshotCamera.beforeOwnerCheckpoint();
    }

    // The pinned receiver's other returns are its identity/order rejections.
    @Inject(method = "accept", at = @At("TAIL"), remap = false)
    private static void racmc$observeAccepted(SwingshotFrame frame, CallbackInfo callback) {
        SwingshotPresentationRegistration.onAcceptedFrame(frame);
        SwingshotCamera.accepted(frame);
    }
}
