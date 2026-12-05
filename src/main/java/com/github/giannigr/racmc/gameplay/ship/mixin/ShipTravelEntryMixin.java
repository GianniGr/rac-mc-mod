package com.github.giannigr.racmc.gameplay.ship.mixin;

import com.github.giannigr.racmc.levels.rac1.novalis.NovalisRoomVisit;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerPlayer.class)
abstract class ShipTravelEntryMixin {
    @ModifyExpressionValue(method = "changeDimension", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/common/CommonHooks;onTravelToDimension(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/resources/ResourceKey;)Z",
            remap = false))
    private boolean racmc$commitCheckedShipTransition(boolean allowed,
                                                       @Local(argsOnly = true) DimensionTransition transition) {
        return NovalisRoomVisit.allowNativeShipTransition((ServerPlayer) (Object) this, transition, allowed);
    }
}
