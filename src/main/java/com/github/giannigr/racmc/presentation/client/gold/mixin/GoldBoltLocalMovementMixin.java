package com.github.giannigr.racmc.presentation.client.gold.mixin;

import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldBoltClient;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
abstract class GoldBoltLocalMovementMixin {
    @Shadow public Input input;
    @Shadow private int autoJumpTime;
    @Shadow protected int sprintTriggerTime;

    @Inject(method = "aiStep", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/neoforged/neoforge/client/ClientHooks;onMovementInputUpdate(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/client/player/Input;)V"))
    private void racmc$clearStagedInput(CallbackInfo callback) {
        if (!Rac1GoldBoltClient.movementLocked((LocalPlayer) (Object) this)) return;
        // Native auto-jump runs after the input event. Discard its pending jump, too.
        autoJumpTime = sprintTriggerTime = 0;
        Rac1GoldBoltClient.clearInput(input);
    }

    @Inject(method = "move", at = @At("HEAD"), cancellable = true)
    private void racmc$pinClientTravel(MoverType type, Vec3 movement, CallbackInfo callback) {
        if (Rac1GoldBoltClient.movementLocked((LocalPlayer) (Object) this)) callback.cancel();
    }
}
