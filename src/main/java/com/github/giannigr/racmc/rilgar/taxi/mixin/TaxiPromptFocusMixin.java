package com.github.giannigr.racmc.rilgar.taxi.mixin;

import com.github.giannigr.racmc.client.rilgar.taxi.RilgarTaxiPromptClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class TaxiPromptFocusMixin {
    @Inject(method = "setWindowActive", at = @At("HEAD"))
    private void racmc$disarmTaxiConfirmationOnBlur(boolean active, CallbackInfo callback) {
        if (!active) RilgarTaxiPromptClient.disarmConfirmation();
    }
}
