package com.github.giannigr.racmc.gameplay.clank.mixin;

import com.github.giannigr.racmc.gameplay.clank.Rac1ClankTravel;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeTraversal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
abstract class ClankPlayerTravelMixin {
    @Unique private int racmc$lastClankAnimationTick = -1;

    @Inject(method="travel(Lnet/minecraft/world/phys/Vec3;)V",at=@At("HEAD"),cancellable=true,require=1)
    private void racmc$clankTravel(Vec3 input, CallbackInfo callback) {
        var player = (Player)(Object)this;
        var result = Rac1ClankTravel.replace(player);
        boolean ledge = (!player.level().isClientSide() || result == Rac1ClankTravel.Result.OTHER_REPLACEMENT)
                && Rac1LedgeTraversal.travel(player, result != Rac1ClankTravel.Result.VANILLA);
        if (result == Rac1ClankTravel.Result.VANILLA && !ledge) return;

        if ((ledge || result == Rac1ClankTravel.Result.LOCAL_PREDICTION) && player.isLocalPlayer()
                && racmc$lastClankAnimationTick != player.tickCount) {
            racmc$lastClankAnimationTick = player.tickCount;
            // Replace the skipped LivingEntity.travel tail after live movement, outside replay.
            player.calculateEntityAnimation(false);
        }
        callback.cancel();
    }
}
