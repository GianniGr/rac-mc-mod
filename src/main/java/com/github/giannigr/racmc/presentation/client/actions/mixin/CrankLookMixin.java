package com.github.giannigr.racmc.presentation.client.actions.mixin;

import com.github.giannigr.racmc.presentation.client.crank.CrankOperatingCamera;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.SmoothDouble;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MouseHandler.class)
abstract class CrankLookMixin {
    @Shadow @Final private SmoothDouble smoothTurnX;
    @Shadow @Final private SmoothDouble smoothTurnY;

    @WrapOperation(method = "turnPlayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
    private void racmc$scriptedCrankLook(LocalPlayer player, double yaw, double pitch, Operation<Void> turn) {
        if (CrankOperatingCamera.ownsLook()) {
            smoothTurnX.reset();
            smoothTurnY.reset();
        } else {
            turn.call(player, yaw, pitch);
        }
    }
}
