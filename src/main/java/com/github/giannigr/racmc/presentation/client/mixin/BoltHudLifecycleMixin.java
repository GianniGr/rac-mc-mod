package com.github.giannigr.racmc.presentation.client.mixin;

import com.github.giannigr.racmc.presentation.client.Rac1BoltHud;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class BoltHudLifecycleMixin {
    @Inject(method = "setWindowActive", at = @At("HEAD"))
    private void racmc$clearBoltRevealsOnBlur(boolean active, CallbackInfo callback) {
        if (!active) Rac1BoltHud.focusLost();
    }

    @Inject(method = "setScreen", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/Minecraft;screen:Lnet/minecraft/client/gui/screens/Screen;",
            opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER))
    private void racmc$observeBoltScreen(Screen requested, CallbackInfo callback) {
        // Observe the actual screen at installation, after NeoForge can cancel or replace the request.
        Rac1BoltHud.observeScreen((Minecraft) (Object) this);
    }
}
