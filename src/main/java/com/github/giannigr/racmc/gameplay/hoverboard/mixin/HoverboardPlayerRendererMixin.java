package com.github.giannigr.racmc.gameplay.hoverboard.mixin;

import com.github.giannigr.racmc.presentation.client.hoverboard.HoverboardVisuals;
import com.github.giannigr.racmc.gameplay.hoverboard.Rac1Hoverboard;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(PlayerRenderer.class)
abstract class HoverboardPlayerRendererMixin {
    @WrapMethod(method = "setupRotations(Lnet/minecraft/client/player/AbstractClientPlayer;Lcom/mojang/blaze3d/vertex/PoseStack;FFFF)V")
    private void racmc$boardYaw(AbstractClientPlayer player, PoseStack pose, float bob, float yaw,
                                 float partial, float scale, Operation<Void> original) {
        if (player.getVehicle() instanceof Rac1Hoverboard board) {
            float heading = Mth.rotLerp(partial, board.yRotO, board.getYRot());
            HoverboardVisuals.posePlayerBank(pose, heading, board.visualBank(partial));
            yaw = heading + HoverboardVisuals.PLAYER_STANCE_YAW;
        }
        original.call(player, pose, bob, yaw, partial, scale);
    }
}
