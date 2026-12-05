package com.github.giannigr.racmc.presentation.client.mine.mixin;

import com.github.giannigr.racmc.presentation.client.Rac1BlasterClient;
import com.github.giannigr.racmc.presentation.client.mine.MineGloveClient;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveItem;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** One physical arm, before PlayerModel copies its pose to the outer sleeve. */
@Mixin(HumanoidModel.class)
abstract class MineGloveArmPoseMixin {
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
    private void racmc$mineCast(LivingEntity entity, float limbSwing, float limbSwingAmount, float age,
                                float headYaw, float headPitch, CallbackInfo callback) {
        if (!(entity instanceof Player player) || !(player.getMainHandItem().getItem() instanceof MineGloveItem)
                || !player.isAlive() || player.isSleeping() || player.isSpectator()) return;
        float partial = Rac1BlasterClient.renderPartial(player);
        float recovery = MineGloveClient.recovery(player, partial);
        float windup = recovery == 0 ? MineGloveClient.windup(player, partial) : 0;
        if (windup == 0 && recovery == 0) return;
        boolean right = player.getMainArm() == HumanoidArm.RIGHT;
        float side = right ? 1 : -1;
        var model = (HumanoidModel<?>) (Object) this;
        var arm = right ? model.rightArm : model.leftArm;
        float load = Mth.sin((float) (Math.PI * Math.min(1, windup * 1.12f)));
        float extend = recovery > 0 ? 1 - recovery : Math.clamp((windup - .4f) / .6f, 0, 1);
        float weight = Math.clamp(load + extend, 0, 1);
        float pitch = headPitch * Mth.DEG_TO_RAD;
        arm.xRot = Mth.lerp(weight, arm.xRot, load * .55f + extend * (-1.52f + pitch));
        arm.yRot = Mth.lerp(weight, arm.yRot, headYaw * Mth.DEG_TO_RAD * extend - side * .24f * load);
        arm.zRot = Mth.lerp(weight, arm.zRot, side * (.25f * load + .10f * extend));
    }
}
