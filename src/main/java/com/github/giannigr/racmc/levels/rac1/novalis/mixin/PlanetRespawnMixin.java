package com.github.giannigr.racmc.levels.rac1.novalis.mixin;

import com.github.giannigr.racmc.levels.rac1.novalis.NovalisRoomVisit;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PlayerList.class)
abstract class PlanetRespawnMixin {
    @WrapMethod(method = "respawn")
    private ServerPlayer racmc$reserveUntilPlaced(ServerPlayer previous, boolean keepEverything,
                                                  Entity.RemovalReason reason, Operation<ServerPlayer> original) {
        try {
            return original.call(previous, keepEverything, reason);
        } finally {
            NovalisRoomVisit.releaseRespawnStand(previous);
        }
    }

    @WrapOperation(method = "respawn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;findRespawnPositionAndUseSpawnBlock(ZLnet/minecraft/world/level/portal/DimensionTransition$PostDimensionTransition;)Lnet/minecraft/world/level/portal/DimensionTransition;"))
    private DimensionTransition racmc$planetRespawn(ServerPlayer previous, boolean keepEverything,
                                                    DimensionTransition.PostDimensionTransition post,
                                                    Operation<DimensionTransition> original) {
        var planet = keepEverything ? null : NovalisRoomVisit.deathDestination(previous, post);
        return planet != null ? planet : original.call(previous, keepEverything, post);
    }
}
