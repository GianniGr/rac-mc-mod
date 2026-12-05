package com.github.giannigr.racmc.presentation.client.mixin;

import com.github.giannigr.racmc.presentation.client.Rac1BoltHud;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
abstract class BoltHudKeyboardMixin {
    @Shadow @Final private Minecraft minecraft;

    // NeoForge's raw key event runs after the screen may have handled the key and returned.
    @Inject(method = "keyPress", at = @At("HEAD"))
    private void racmc$observeBoltTab(long window, int key, int scan, int action, int modifiers, CallbackInfo callback) {
        if (key == GLFW.GLFW_KEY_TAB && window == minecraft.getWindow().getWindow()) {
            Rac1BoltHud.observeTab(minecraft, action);
        }
    }
}
