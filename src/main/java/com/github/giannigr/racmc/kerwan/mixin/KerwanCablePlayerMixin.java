package com.github.giannigr.racmc.kerwan.mixin;

import com.github.giannigr.racmc.kerwan.KerwanCablePose;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
abstract class KerwanCablePlayerMixin implements KerwanCablePose {
    @Unique
    private static final EntityDataAccessor<Integer> RACMC_CABLE_POSE =
            SynchedEntityData.defineId(Player.class, EntityDataSerializers.INT);

    @Inject(method = "defineSynchedData", at = @At("TAIL"))
    private void racmc$defineCablePose(SynchedEntityData.Builder builder, CallbackInfo callback) {
        builder.define(RACMC_CABLE_POSE, IDLE);
    }

    @Override
    public int racmc$cablePose() {
        return ((Player) (Object) this).getEntityData().get(RACMC_CABLE_POSE);
    }

    @Override
    public void racmc$cablePose(int phase) {
        ((Player) (Object) this).getEntityData().set(RACMC_CABLE_POSE, phase);
    }
}
