package com.github.giannigr.racmc.gameplay.collision.rac1.mixin;

import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionWorld;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.Main;
import net.minecraft.world.level.storage.LevelStorageSource.LevelStorageAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Main.class)
abstract class DedicatedNovalisLaunchMixin {
    @WrapOperation(method = "main", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/storage/LevelStorageSource$LevelStorageAccess;hasWorldData()Z"))
    private static boolean racmc$recordNewWorld(LevelStorageAccess storage, Operation<Boolean> original) {
        boolean existing = original.call(storage);
        NovalisCollisionWorld.dedicatedLaunch(storage, existing);
        return existing;
    }
}
