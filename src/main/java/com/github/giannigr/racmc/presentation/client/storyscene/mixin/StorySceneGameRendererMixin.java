package com.github.giannigr.racmc.presentation.client.storyscene.mixin;

import com.github.giannigr.racmc.presentation.client.storyscene.StoryScenePreview;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class StorySceneGameRendererMixin {
    @Shadow public abstract Camera getMainCamera();

    @Inject(method = {"bobView", "bobHurt"}, at = @At("HEAD"), cancellable = true)
    private void racmc$storySceneSuppressBob(PoseStack pose, float partialTick, CallbackInfo callback) {
        if (StoryScenePreview.view(getMainCamera()) != null) callback.cancel();
    }

    @Inject(method = "renderItemInHand", at = @At("HEAD"), cancellable = true)
    private void racmc$storySceneSuppressHand(Camera camera, float partialTick, Matrix4f projection,
                                              CallbackInfo callback) {
        if (StoryScenePreview.view(camera) != null) callback.cancel();
    }
}
