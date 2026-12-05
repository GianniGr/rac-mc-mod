package com.github.giannigr.racmc.gameplay.hoverboard.mixin;

import com.github.giannigr.racmc.gameplay.hoverboard.Rac1Hoverboard;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
abstract class HoverboardSneakMixin {
    @Inject(method = "wantsToStopRiding", at = @At("HEAD"), cancellable = true)
    private void racmc$boardUsesCheckedExit(CallbackInfoReturnable<Boolean> callback) {
        if (((Player) (Object) this).getVehicle() instanceof Rac1Hoverboard) callback.setReturnValue(false);
    }
}
