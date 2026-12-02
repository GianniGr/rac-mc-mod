package com.github.giannigr.racmc.hoverboard.mixin;

import com.github.giannigr.racmc.hoverboard.Rac1Hoverboard;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerModel.class)
abstract class HoverboardPlayerModelMixin {
    @Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/model/HumanoidModel;setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", shift = At.Shift.AFTER))
    private void racmc$boardStance(LivingEntity player, float stride, float swing, float age,
                                   float headYaw, float headPitch, CallbackInfo callback) {
        if (!(player.getVehicle() instanceof Rac1Hoverboard board)) return;
        var model = (PlayerModel<?>) (Object) this;
        float partial = Mth.clamp(age - player.tickCount, 0, 1);
        float yaw = Mth.rotLerp(partial, player.yHeadRotO, player.yHeadRot);
        float heading = Mth.rotLerp(partial, board.yRotO, board.getYRot());
        model.head.yRot = Mth.clamp(Mth.wrapDegrees(yaw - heading - 75), -120, 120) * Mth.DEG_TO_RAD;
        model.hat.copyFrom(model.head);
        model.leftLeg.xRot = 0.04F;
        model.rightLeg.xRot = -0.07F;
        model.leftLeg.zRot = -0.23F;
        model.rightLeg.zRot = 0.23F;
        model.leftLeg.yRot = -0.13F;
        model.rightLeg.yRot = 0.18F;
        model.body.xRot = board.isBoosting() ? 0.30F : 0.14F;
        if (!player.isUsingItem() && model.attackTime == 0) {
            model.leftArm.xRot = -0.33F;
            model.rightArm.xRot = -0.26F;
            model.leftArm.zRot = board.isBoardGrounded() ? -0.50F : -0.83F;
            model.rightArm.zRot = -model.leftArm.zRot;
        }
    }
}
