package com.github.giannigr.racmc.ship.mixin;

import com.github.giannigr.racmc.ship.ShipPilotInput;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(MouseHandler.class)
abstract class ShipMouseMixin {
    @ModifyArgs(method = "turnPlayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"))
    private void racmc$steerFromMouse(Args args) {
        // Vanilla has already applied sensitivity, smoothing and Y inversion.
        if (ShipPilotInput.steerMouse(args.get(0), args.get(1))) {
            args.set(0, 0D);
            args.set(1, 0D);
        }
    }
}
