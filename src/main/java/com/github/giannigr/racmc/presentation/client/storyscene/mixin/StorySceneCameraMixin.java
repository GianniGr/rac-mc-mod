package com.github.giannigr.racmc.presentation.client.storyscene.mixin;

import com.github.giannigr.racmc.presentation.client.storyscene.StoryScenePreview;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
abstract class StorySceneCameraMixin {
    @Shadow protected abstract void setRotation(float yaw, float pitch, float roll);
    @Shadow protected abstract void setPosition(Vec3 position);
    @Shadow private boolean detached;

    @Inject(method = "setup", at = @At("TAIL"))
    private void racmc$storySceneCamera(BlockGetter level, Entity entity, boolean thirdPerson, boolean reversed,
                                      float partialTick, CallbackInfo callback) {
        var view = StoryScenePreview.view((Camera) (Object) this);
        if (view == null) return;
        detached = false;
        setPosition(view.eye());
        setRotation(view.yaw(), view.pitch(), view.roll());
    }
}
