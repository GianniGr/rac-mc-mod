package com.github.giannigr.racmc.gameplay.loot.mixin;

import com.github.giannigr.racmc.gameplay.loot.Rac1AmmoPresentationNetwork;
import com.github.giannigr.racmc.gameplay.loot.Rac1CrateAmmoDrop;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
abstract class CrateAmmoTakePacketMixin {
    @WrapOperation(method = "take", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerChunkCache;broadcast(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/network/protocol/Packet;)V"))
    private void racmc$replaceVanillaTakeForOptedInTrackers(ServerChunkCache cache, Entity entity, Packet<?> packet,
                                                           Operation<Void> original) {
        if (entity instanceof ItemEntity item && Rac1CrateAmmoDrop.isMarked(item)) {
            // These clients get separate accepted-only flight and native stack data/removal.
            // Legacy viewers retain the native packet; player inventory/stat hooks still run.
            for (var observer : cache.chunkMap.getPlayersWatching(item)) {
                if (!Rac1AmmoPresentationNetwork.hasTakeChannel(observer)) observer.connection.send(packet);
            }
        } else {
            original.call(cache, entity, packet);
        }
    }
}
