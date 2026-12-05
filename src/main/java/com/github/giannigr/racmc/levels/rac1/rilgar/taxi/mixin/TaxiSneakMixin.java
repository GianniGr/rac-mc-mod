package com.github.giannigr.racmc.levels.rac1.rilgar.taxi.mixin;

import com.github.giannigr.racmc.levels.rac1.rilgar.taxi.RilgarTaxiEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
abstract class TaxiSneakMixin {
    @Inject(method = "wantsToStopRiding", at = @At("HEAD"), cancellable = true)
    private void racmc$taxiUsesCheckedExit(CallbackInfoReturnable<Boolean> callback) {
        if (((Player) (Object) this).getVehicle() instanceof RilgarTaxiEntity) callback.setReturnValue(false);
    }
}
