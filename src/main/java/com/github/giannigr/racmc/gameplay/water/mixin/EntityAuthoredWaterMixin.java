package com.github.giannigr.racmc.gameplay.water.mixin;

import com.github.giannigr.racmc.gameplay.water.AuthoredWater;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.common.extensions.IEntityExtension;
import net.neoforged.neoforge.fluids.FluidType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class EntityAuthoredWaterMixin implements IEntityExtension {
    @Shadow private FluidType forgeFluidTypeOnEyes;
    @Shadow protected abstract void setFluidTypeHeight(FluidType type, double height);

    // Both LocalPlayer's sprint checks and Entity.updateSwimming use the inherited NeoForge predicate.
    @Override
    public boolean canStartSwimming() {
        if (IEntityExtension.super.canStartSwimming()) return true;
        if (!((Object) this instanceof Player player) || !player.isInWater() || !player.isEyeInFluid(FluidTags.WATER)
                || player.isPassenger() || player.isSpectator() || player.getAbilities().flying || player.isFallFlying()
                || !player.canSwimInFluidType(NeoForgeMod.WATER_TYPE.value())
                || !AuthoredWater.containsFeetAndEyes(player)) return false;

        var level = player.level();
        var feet = player.blockPosition();
        return level.getFluidState(feet).isEmpty() && !level.getBlockState(feet).isSuffocating(level, feet);
    }

    @Inject(method = "updateFluidHeightAndDoFluidPushing()V", at = @At("TAIL"))
    private void racmc$fillFromAuthoredWater(CallbackInfo callback) {
        Entity entity = (Entity) (Object) this;
        var contact = AuthoredWater.contact(entity, entity.getBoundingBox().deflate(.001));
        if (contact == null) return;
        var water = NeoForgeMod.WATER_TYPE.value();
        setFluidTypeHeight(water, Math.max(contact.depth(), entity.getFluidTypeHeight(water)));
        if (entity.isPushedByFluid(water)) {
            entity.setDeltaMovement(entity.getDeltaMovement().add(contact.current().scale(Math.min(1, contact.depth()))));
        }
    }

    @Inject(method = "updateFluidOnEyes", at = @At("TAIL"))
    private void racmc$checkAuthoredWaterAtEye(CallbackInfo callback) {
        Entity entity = (Entity) (Object) this;
        var eye = entity.getEyePosition();
        if (forgeFluidTypeOnEyes.isAir() && AuthoredWater.contains(entity.level(), entity, eye)
                && !(entity.getVehicle() instanceof Boat boat && !boat.isUnderWater()
                        && boat.getBoundingBox().maxY >= eye.y && boat.getBoundingBox().minY <= eye.y)) {
            forgeFluidTypeOnEyes = NeoForgeMod.WATER_TYPE.value();
        }
    }

    @Inject(method = "isFree(Lnet/minecraft/world/phys/AABB;)Z", at = @At("RETURN"), cancellable = true)
    private void racmc$checkAuthoredWaterAtSwimExit(AABB box, CallbackInfoReturnable<Boolean> callback) {
        Entity entity = (Entity) (Object) this;
        if (callback.getReturnValueZ() && AuthoredWater.contact(entity, box) != null) {
            callback.setReturnValue(false);
        }
    }
}
