package com.github.giannigr.racmc.gameplay.collision.rac1.mixin;

import com.github.giannigr.racmc.presentation.collision.NovalisCollisionClient;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
abstract class ClientNovalisPredictionMixin {
    @Shadow @Final private ClientPacketListener connection;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void racmc$attachNovalisCollision(CallbackInfo callback) {
        NovalisCollisionClient.attach((ClientLevel) (Object) this, connection.getConnection());
    }
}
