package com.github.giannigr.racmc.gameplay.gold.mixin;

import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltStage;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
abstract class GoldBoltEntityMoveMixin {
    @Inject(method = "move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V",
            at = @At("HEAD"), cancellable = true)
    private void racmc$holdGoldBoltFeet(MoverType type, Vec3 delta, CallbackInfo callback) {
        // Travel has its own existing guard; pistons and other native moves also enter here.
        // Zero movement still takes the native path. Teleports use placement APIs, not move().
        if ((Object) this instanceof ServerPlayer player && delta.lengthSqr() != 0
                && Rac1GoldBoltStage.blocks(player)) {
            callback.cancel();
        }
    }
}
