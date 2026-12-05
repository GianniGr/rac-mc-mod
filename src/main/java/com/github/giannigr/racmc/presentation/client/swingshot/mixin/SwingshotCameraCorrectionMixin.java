package com.github.giannigr.racmc.presentation.client.swingshot.mixin;

import com.github.giannigr.racmc.presentation.client.crank.CrankCameraCurve;
import com.github.giannigr.racmc.presentation.client.crank.CrankOperatingCamera;
import com.github.giannigr.racmc.presentation.client.swingshot.SwingshotCamera;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class SwingshotCameraCorrectionMixin {
    @Inject(method = "handleMovePlayer", at = @At("TAIL"))
    private void racmc$clearAfterNativeCorrection(ClientboundPlayerPositionPacket packet, CallbackInfo callback) {
        SwingshotCamera.clear();
    }

    @Mixin(value = CrankOperatingCamera.class, remap = false)
    public interface CrankReturn {
        // A pending return can resume when crank art becomes available, even if detachedReturn() is false.
        @Accessor("returning")
        static CrankCameraCurve.Pose racmc$pendingReturn() {
            throw new AssertionError();
        }
    }
}
