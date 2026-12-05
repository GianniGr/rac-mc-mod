package com.github.giannigr.racmc.levels.rac1.kerwan.mixin;

import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCablePose;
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
    @Unique
    private static final EntityDataAccessor<Float> RACMC_CABLE_HEADING =
            SynchedEntityData.defineId(Player.class, EntityDataSerializers.FLOAT);

    @Inject(method = "defineSynchedData", at = @At("TAIL"))
    private void racmc$defineCablePose(SynchedEntityData.Builder builder, CallbackInfo callback) {
        builder.define(RACMC_CABLE_POSE, IDLE);
        builder.define(RACMC_CABLE_HEADING, Float.NaN);
    }

    @Override
    public int racmc$cablePose() {
        return ((Player) (Object) this).getEntityData().get(RACMC_CABLE_POSE);
    }

    @Override
    public void racmc$cablePose(int phase) {
        ((Player) (Object) this).getEntityData().set(RACMC_CABLE_POSE, phase);
    }

    @Override
    public float racmc$cableHeading() {
        return ((Player) (Object) this).getEntityData().get(RACMC_CABLE_HEADING);
    }

    @Override
    public void racmc$cableHeading(float heading) {
        ((Player) (Object) this).getEntityData().set(RACMC_CABLE_HEADING, heading);
    }
}
