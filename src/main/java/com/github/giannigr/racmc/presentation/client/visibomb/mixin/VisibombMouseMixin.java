package com.github.giannigr.racmc.presentation.client.visibomb.mixin;

import com.github.giannigr.racmc.presentation.client.visibomb.VisibombClient;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.SmoothDouble;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
abstract class VisibombMouseMixin {
    @Shadow @Final private SmoothDouble smoothTurnX;
    @Shadow @Final private SmoothDouble smoothTurnY;
    @Unique private boolean racmc$wasFollowingMissile;

    @Inject(method = "turnPlayer", at = @At("HEAD"))
    private void racmc$separateMissileMouseSmoothing(CallbackInfo ci) {
        boolean following = VisibombClient.following();
        if (following != racmc$wasFollowingMissile) {
            racmc$wasFollowingMissile = following;
            smoothTurnX.reset();
            smoothTurnY.reset();
        }
    }

    @WrapOperation(method = "turnPlayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
    private void racmc$steerVisibomb(LocalPlayer player, double yaw, double pitch, Operation<Void> turn) {
        if (!VisibombClient.steerWithMouse(player, yaw, pitch)) turn.call(player, yaw, pitch);
    }
}
