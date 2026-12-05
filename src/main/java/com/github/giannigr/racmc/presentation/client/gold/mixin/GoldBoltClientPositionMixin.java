package com.github.giannigr.racmc.presentation.client.gold.mixin;

import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldBoltClient;
import com.github.giannigr.racmc.presentation.collision.Rac1LedgeMirror;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class GoldBoltClientPositionMixin {
    @Inject(method = "handleMovePlayer", at = @At("TAIL"))
    private void racmc$observeServerPosition(ClientboundPlayerPositionPacket packet, CallbackInfo callback) {
        Rac1GoldBoltClient.serverPositionApplied((ClientPacketListener) (Object) this);
        Rac1LedgeMirror.serverCorrection((ClientPacketListener) (Object) this);
    }
}
