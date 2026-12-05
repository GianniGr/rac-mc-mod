package com.github.giannigr.racmc.levels.rac1.kerwan.mixin;

import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableLocalOwner;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class KerwanCableClientPacketMixin implements KerwanCableNetwork.Receiver {
    @Inject(method = "handleMovePlayer", at = @At("TAIL"))
    private void racmc$cableVanillaPosition(ClientboundPlayerPositionPacket packet, CallbackInfo callback) {
        var player = racmc$cablePlayer();
        if (player != null) ((KerwanCableLocalOwner) player).racmc$cableBaseline(packet.getId());
    }

    @Override public void racmc$cableUpdate(KerwanCableNetwork.Update update) {
        var player = racmc$cablePlayer();
        if (player != null) ((KerwanCableLocalOwner) player).racmc$cableUpdate(update);
    }

    @Unique
    private LocalPlayer racmc$cablePlayer() {
        var client = Minecraft.getInstance();
        var listener = (ClientPacketListener) (Object) this;
        var player = client.player;
        return player != null && client.getConnection() == listener && player.connection == listener
                && listener.isAcceptingMessages() && player.level() == client.level ? player : null;
    }
}
