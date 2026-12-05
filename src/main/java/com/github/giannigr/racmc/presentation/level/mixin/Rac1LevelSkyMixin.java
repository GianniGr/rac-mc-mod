package com.github.giannigr.racmc.presentation.level.mixin;

import com.github.giannigr.racmc.presentation.level.Rac1LevelDisplay;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class Rac1LevelSkyMixin {
    @Shadow private ClientLevel level;

    // First call inside the NORMAL sky branch, after NeoForge's override, fog setup and vanilla vetoes.
    @Inject(method = "renderSky", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;getSkyColor(Lnet/minecraft/world/phys/Vec3;F)Lnet/minecraft/world/phys/Vec3;"),
            cancellable = true, require = 0)
    private void racmc$replaceNormalSky(Matrix4f view, Matrix4f projection, float partialTick, Camera camera,
                                       boolean foggy, Runnable fogSetup, CallbackInfo callback) {
        if (Rac1LevelDisplay.replaceVanillaSky((LevelRenderer) (Object) this, level, camera, view, projection, partialTick)) {
            callback.cancel();
        }
    }
}
