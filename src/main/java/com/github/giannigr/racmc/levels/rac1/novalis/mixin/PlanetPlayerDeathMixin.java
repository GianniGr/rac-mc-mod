package com.github.giannigr.racmc.levels.rac1.novalis.mixin;

import com.github.giannigr.racmc.levels.rac1.novalis.PlanetDeathRules;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Player.class)
abstract class PlanetPlayerDeathMixin {
    @WrapOperation(method = {"dropEquipment", "getBaseExperienceReward"},
            at = @At(value = "INVOKE", target = PlanetDeathRules.GET_BOOLEAN), require = 2)
    private boolean racmc$keepPlanetInventory(GameRules rules, GameRules.Key<GameRules.BooleanValue> key,
                                              Operation<Boolean> original) {
        return (Object) this instanceof ServerPlayer player && PlanetDeathRules.keepsInventory(player)
                || original.call(rules, key);
    }
}
