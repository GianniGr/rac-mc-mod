package com.github.giannigr.racmc.levels.rac1.novalis.mixin;

import com.github.giannigr.racmc.levels.rac1.novalis.PlanetDeathRules;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerPlayer.class)
abstract class PlanetPlayerRestoreMixin {
    @WrapOperation(method = "restoreFrom", at = @At(value = "INVOKE", target = PlanetDeathRules.GET_BOOLEAN))
    private boolean racmc$restorePlanetInventory(GameRules rules, GameRules.Key<GameRules.BooleanValue> key,
                                                 Operation<Boolean> original, ServerPlayer previous) {
        return PlanetDeathRules.keepsInventory(previous) || original.call(rules, key);
    }
}
