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
abstract class SwingshotCameraMixin implements SwingshotCamera.FramePosition {
    @Shadow protected abstract void setPosition(Vec3 position);

    @Unique private Vec3 racmc$stockPosition;
    @Unique private Vec3 racmc$renderPosition;

    @Inject(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;setPosition(DDD)V",
            shift = At.Shift.AFTER))
    private void racmc$firstPersonPivot(BlockGetter level, Entity entity, boolean detached, boolean reversed,
                                      float partial, CallbackInfo callback) {
        racmc$forgetFramePosition();
        if (!detached) racmc$adjustPivot((Camera) (Object) this, 0);
    }

    // NeoForge has supplied the zoom distance and applied the front/rear orientation by this call.
    // The existing native/triangle zoom implementation still runs with the selected pivot.
    @WrapOperation(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"))
    private float racmc$thirdPersonPivot(Camera camera, float zoom, Operation<Float> original) {
        racmc$adjustPivot(camera, zoom);
        float clipped = original.call(camera, zoom);
        // The envelope includes both full booms. Any additional clipping invalidates this offset.
        if (clipped != zoom && racmc$stockPosition != null) {
            racmc$restoreStockPosition();
            SwingshotCamera.clear();
        }
        return clipped;
    }

    @WrapOperation(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;move(FFF)V",
            ordinal = 0))
    private void racmc$thirdPersonPosition(Camera camera, float distance, float dy, float dx, Operation<Void> original) {
        if (racmc$stockPosition == null) {
            original.call(camera, distance, dy, dx);
            return;
        }
        Vec3 offset = racmc$renderPosition.subtract(racmc$stockPosition);
        setPosition(racmc$stockPosition);
        original.call(camera, distance, dy, dx);
        // Capture the exact native position, including the native float rotation of the boom.
        racmc$stockPosition = camera.getPosition();
        racmc$renderPosition = racmc$stockPosition.add(offset);
        setPosition(racmc$renderPosition);
    }

    @Inject(method = "reset", at = @At("TAIL"))
    private void racmc$resetPivot(CallbackInfo callback) {
        racmc$forgetFramePosition();
        if ((Object) this == Minecraft.getInstance().gameRenderer.getMainCamera()) SwingshotCamera.clear();
    }

    @Unique
    private void racmc$adjustPivot(Camera camera, float zoom) {
        Vec3 stock = camera.getPosition();
        Vec3 pivot = SwingshotCamera.pivot(camera, zoom);
        if (pivot == stock) return;
        racmc$stockPosition = stock;
        racmc$renderPosition = pivot;
        setPosition(pivot);
    }

    @Override
    public void racmc$restoreStockPosition() {
        Camera camera = (Camera) (Object) this;
        // A later camera pose (e.g. crank or story) takes control of the position.
        if (racmc$stockPosition != null && camera.getPosition() == racmc$renderPosition) {
            setPosition(racmc$stockPosition);
        }
        racmc$forgetFramePosition();
    }

    @Unique
    private void racmc$forgetFramePosition() {
        racmc$stockPosition = null;
        racmc$renderPosition = null;
    }
}
