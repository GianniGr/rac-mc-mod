package com.github.giannigr.racmc.levels.rac1.kerwan.mixin;

import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableTravel;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.List;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class KerwanCableConnectionMixin {
    @Shadow public ServerPlayer player;

    @WrapOperation(method = "teleport(DDDFFLjava/util/Set;)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;send(Lnet/minecraft/network/protocol/Packet;)V"))
    private void racmc$cableBundleBaseline(ServerGamePacketListenerImpl listener, Packet<?> packet,
                                           Operation<Void> send) {
        if (!(packet instanceof ClientboundPlayerPositionPacket baseline)) {
            send.call(listener, packet);
        } else if (KerwanCableTravel.sendingRelease(player)) {
            // The absolute position clears client velocity. Apply native motion in the same main-thread
            // bundle, before any client tick, using normal vanilla teleport and motion handlers.
            var motion = new ClientboundSetEntityMotionPacket(player);
            send.call(listener, new ClientboundBundlePacket(List.of(baseline, motion)));
            player.serverLevel().getChunkSource().broadcast(player, motion);
        } else {
            var entry = KerwanCableTravel.entryUpdate(player, baseline.getId());
            send.call(listener, entry == null ? baseline
                    : new ClientboundBundlePacket(List.of(baseline, new ClientboundCustomPayloadPacket(entry))));
        }
    }
}
