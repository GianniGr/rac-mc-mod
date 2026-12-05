package com.github.giannigr.racmc.levels.rac1.kerwan.mixin;

import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableLocalOwner;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableNetwork.Update;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableOwnerState;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCablePose;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(LocalPlayer.class)
abstract class KerwanCableLocalPlayerMixin implements KerwanCableLocalOwner {
    @Shadow @Final public ClientPacketListener connection;
    @Shadow private double xLast;
    @Shadow private double yLast1;
    @Shadow private double zLast;
    @Shadow private int positionReminder;

    @Unique private final KerwanCableOwnerState racmc$cableOwner = new KerwanCableOwnerState();

    @Override public boolean racmc$cableOwnsTravel() {
        return connection.hasChannel(Update.TYPE) ? racmc$cableOwner.active()
                : KerwanCablePose.of((LocalPlayer) (Object) this) != KerwanCablePose.IDLE;
    }

    @Override public void racmc$cableBaseline(int teleport) {
        if (racmc$cableOwner.active()) racmc$cableResetSentFeet((LocalPlayer) (Object) this);
        racmc$cableOwner.baseline(teleport);
    }

    @Override public void racmc$cableUpdate(Update update) {
        var player = (LocalPlayer) (Object) this;
        if (!KerwanLevel.LEVEL.equals(player.level().dimension()) || player.isRemoved()
                || player.getId() != update.actorId() || !player.getUUID().equals(update.actor())
                || !racmc$cableOwner.accept(update)) return;
        var feet = update.feet();
        player.setPos(feet.x, feet.y, feet.z);
        player.setDeltaMovement(update.velocity());
        player.setOnGround(update.grounded());
        player.resetFallDistance();
        racmc$cableResetSentFeet(player);
    }

    @Unique
    private void racmc$cableResetSentFeet(LocalPlayer player) {
        // LocalPlayer's sendPosition cache is separate from the position in the immediate vanilla ACK/PosRot pair.
        xLast = player.getX();
        yLast1 = player.getY();
        zLast = player.getZ();
        positionReminder = 0;
    }
}
