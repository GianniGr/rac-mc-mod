package com.github.giannigr.racmc.presentation.client.actions.mixin;

import com.github.giannigr.racmc.presentation.client.crank.CrankOperatingCamera;
import com.github.giannigr.racmc.presentation.client.settings.RacClientPreferences;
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
abstract class CrankCameraMixin {
    @Shadow private boolean detached;
    @Shadow protected abstract void setPosition(Vec3 position);
    @Shadow protected abstract void setRotation(float yaw, float pitch, float roll);

    @Inject(method = "setup", at = @At("RETURN"))
    private void racmc$applyCrankView(BlockGetter level, Entity actor, boolean detached,
            boolean mirrored, float partial, CallbackInfo callback) {
        var pose = CrankOperatingCamera.adjust((Camera) (Object) this, partial);
        if (pose == null) return;
        detached = true;
        setPosition(pose.eye());
        setRotation((float) Math.toDegrees(pose.yaw()), (float) Math.toDegrees(pose.pitch()),
                pose.displayRoll(RacClientPreferences.snapshot().reducedCameraMotion()));
    }
}
