package com.github.giannigr.racmc.presentation.client.swingshot.mixin;

import com.github.giannigr.racmc.presentation.client.swingshot.SwingshotCamera;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
abstract class SwingshotCameraMixin {
    @Shadow protected abstract void setPosition(Vec3 position);

    @Inject(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setPosition(DDD)V",
            shift = At.Shift.AFTER))
    private void racmc$firstPersonPivot(BlockGetter level, Entity entity, boolean detached, boolean reversed,
                                      float partial, CallbackInfo callback) {
        if (!detached) racmc$adjustPivot((Camera) (Object) this, 0);
    }

    // NeoForge has supplied the zoom distance and applied the front/rear orientation by this call.
    // The existing native/triangle zoom implementation still runs with the selected pivot.
    @WrapOperation(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"))
    private float racmc$thirdPersonPivot(Camera camera, float zoom, Operation<Float> original) {
        racmc$adjustPivot(camera, zoom);
        return original.call(camera, zoom);
    }

    @Inject(method = "reset", at = @At("TAIL"))
    private void racmc$resetPivot(CallbackInfo callback) {
        if ((Object) this == Minecraft.getInstance().gameRenderer.getMainCamera()) SwingshotCamera.clear();
    }

    @Unique
    private void racmc$adjustPivot(Camera camera, float zoom) {
        Vec3 pivot = SwingshotCamera.pivot(camera, zoom);
        if (pivot != camera.getPosition()) setPosition(pivot);
    }
}
