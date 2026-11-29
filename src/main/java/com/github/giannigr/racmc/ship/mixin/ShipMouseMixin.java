package com.github.giannigr.racmc.ship.mixin;

import com.github.giannigr.racmc.ship.ShipPilotInput;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(MouseHandler.class)
abstract class ShipMouseMixin {
    @ModifyArg(method = "turnPlayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"), index = 0)
    private double racmc$steerFromHorizontalMouse(double horizontal) {
        return ShipPilotInput.horizontalMouse(horizontal);
    }
}
