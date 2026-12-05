package com.github.giannigr.racmc.presentation.client.gold.mixin;

import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldBoltClient;
import net.minecraft.client.CameraType;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Options.class)
abstract class GoldBoltCameraTypeMixin {
    @Inject(method = "setCameraType", at = @At("HEAD"))
    private void racmc$observePerspective(CameraType next, CallbackInfo callback) {
        Rac1GoldBoltClient.perspectiveChanged((Options) (Object) this, next);
    }
}
