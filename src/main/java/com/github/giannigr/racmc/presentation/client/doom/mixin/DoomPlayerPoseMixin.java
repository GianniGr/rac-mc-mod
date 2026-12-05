package com.github.giannigr.racmc.presentation.client.doom.mixin;

import com.github.giannigr.racmc.presentation.client.doom.DoomClient;
import com.github.giannigr.racmc.gameplay.weapons.doom.GloveOfDoomItem;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Applies the short cast to the same physical joint the native item layer uses. */
@Mixin(PlayerModel.class)
abstract class DoomPlayerPoseMixin {
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void racmc$doomCast(LivingEntity entity, float limbSwing, float limbAmount, float age,
                                float headYaw, float headPitch, CallbackInfo callback) {
        if (!(entity instanceof AbstractClientPlayer player) || player.isSleeping() || player.isFallFlying()
                || !(player.getMainHandItem().getItem() instanceof GloveOfDoomItem)) return;
        var model = (PlayerModel<?>) (Object) this;
        var motion = DoomClient.motion(player, Math.clamp(age - player.tickCount, 0, 1));
        boolean left = player.getMainArm() == HumanoidArm.LEFT;
        var hand = left ? model.leftArm : model.rightArm;
        float side = left ? -1 : 1;
        hand.xRot += .58f * motion.back() - 1.22f * motion.cast() - .42f * motion.follow();
        hand.yRot += side * (.27f * motion.back() - .22f * motion.cast());
        hand.zRot += side * (.25f * motion.back() - .16f * motion.follow());
        (left ? model.leftSleeve : model.rightSleeve).copyFrom(hand);
    }
}
