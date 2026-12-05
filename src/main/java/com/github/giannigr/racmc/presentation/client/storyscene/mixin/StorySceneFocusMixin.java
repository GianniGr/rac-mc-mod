package com.github.giannigr.racmc.presentation.client.storyscene.mixin;

import com.github.giannigr.racmc.presentation.client.storyscene.StoryScenePreview;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class StorySceneFocusMixin {
    @Inject(method = "setWindowActive", at = @At("TAIL"))
    private void racmc$storySceneFocus(boolean focused, CallbackInfo callback) {
        StoryScenePreview.focusChanged((Minecraft) (Object) this, focused);
    }
}
