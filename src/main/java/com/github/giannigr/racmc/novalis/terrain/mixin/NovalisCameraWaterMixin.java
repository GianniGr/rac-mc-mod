package com.github.giannigr.racmc.novalis.terrain.mixin;

import com.github.giannigr.racmc.novalis.terrain.NovalisExteriorWater;
import com.github.giannigr.racmc.novalis.waterworks.WaterworksSlide;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
abstract class NovalisCameraWaterMixin {
    @Shadow private BlockGetter level;
    @Shadow private Vec3 position;

    @Inject(method = "getFluidInCamera", at = @At("RETURN"), cancellable = true)
    private void racmc$novalisUnderwaterFog(CallbackInfoReturnable<FogType> callback) {
        if (((Camera) (Object) this).getEntity() instanceof Player player && WaterworksSlide.suppressBasinContact(player)) return;
        if (callback.getReturnValue() == FogType.NONE && level instanceof Level target
                && NovalisExteriorWater.contains(target, position)) {
            callback.setReturnValue(FogType.WATER);
        }
    }
}
