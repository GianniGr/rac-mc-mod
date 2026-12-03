package com.github.giannigr.racmc.novalis.terrain.mixin;

import com.github.giannigr.racmc.novalis.terrain.NovalisExteriorWater;
import com.github.giannigr.racmc.novalis.waterworks.WaterworksSlide;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.fluids.FluidType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class NovalisEntityWaterMixin {
    @Shadow private FluidType forgeFluidTypeOnEyes;
    @Shadow protected abstract void setFluidTypeHeight(FluidType type, double height);

    @Inject(method = "updateFluidHeightAndDoFluidPushing()V", at = @At("TAIL"))
    private void racmc$fillFromNovalisBasin(CallbackInfo callback) {
        Entity entity = (Entity) (Object) this;
        if (entity instanceof Player player && WaterworksSlide.suppressBasinContact(player)) return;
        var contact = NovalisExteriorWater.contact(entity.level(), entity.getBoundingBox().deflate(.001));
        if (contact == null) return;
        var water = NeoForgeMod.WATER_TYPE.value();
        setFluidTypeHeight(water, Math.max(contact.depth(), entity.getFluidTypeHeight(water)));
        if (entity.isPushedByFluid(water)) {
            entity.setDeltaMovement(entity.getDeltaMovement().add(contact.current().scale(Math.min(1, contact.depth()))));
        }
    }

    @Inject(method = "updateFluidOnEyes", at = @At("TAIL"))
    private void racmc$checkNovalisWaterAtEye(CallbackInfo callback) {
        Entity entity = (Entity) (Object) this;
        if (entity instanceof Player player && WaterworksSlide.suppressBasinContact(player)) return;
        var eye = entity.getEyePosition();
        if (forgeFluidTypeOnEyes.isAir() && NovalisExteriorWater.contains(entity.level(), eye)
                && !(entity.getVehicle() instanceof Boat boat && !boat.isUnderWater()
                        && boat.getBoundingBox().maxY >= eye.y && boat.getBoundingBox().minY <= eye.y)) {
            forgeFluidTypeOnEyes = NeoForgeMod.WATER_TYPE.value();
        }
    }

    @Inject(method = "isFree(Lnet/minecraft/world/phys/AABB;)Z", at = @At("RETURN"), cancellable = true)
    private void racmc$checkNovalisWaterAtSwimExit(AABB box, CallbackInfoReturnable<Boolean> callback) {
        Entity entity = (Entity) (Object) this;
        if (entity instanceof Player player && WaterworksSlide.suppressBasinContact(player)) return;
        if (callback.getReturnValueZ() && NovalisExteriorWater.contact(entity.level(), box) != null) {
            callback.setReturnValue(false);
        }
    }
}
