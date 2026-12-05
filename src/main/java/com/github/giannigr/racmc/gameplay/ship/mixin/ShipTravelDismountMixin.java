package com.github.giannigr.racmc.gameplay.ship.mixin;

import com.github.giannigr.racmc.levels.rac1.novalis.NovalisRoomVisit;
import com.github.giannigr.racmc.gameplay.ship.Rac1TravelShip;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Entity.class)
abstract class ShipTravelDismountMixin {
    @WrapOperation(method = "removeVehicle", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/event/EventHooks;canMountEntity(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;Z)Z",
            remap = false))
    private boolean racmc$revalidateBeforeShipDismount(Entity rider, Entity vehicle, boolean mounting,
                                                       Operation<Boolean> original) {
        boolean allowed = original.call(rider, vehicle, mounting);
        return !(vehicle instanceof Rac1TravelShip) ? allowed
                : NovalisRoomVisit.allowNativeShipDismount(rider, vehicle, allowed);
    }
}
