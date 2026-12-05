package com.github.giannigr.racmc.presentation.client.actions;

import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableLayout;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCablePose;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/** Fits both native hand edges to the same rail point in grab and slide. */
public final class KerwanCablePlayerPose {
    private static final double PIXELS = 16;
    private static final double PLAYER_RENDER_SCALE = .9375;
    private static final double MODEL_ORIGIN = 1.501;
    // Both arm meshes have a 12 px cube starting 2 px above the shoulder pivot.
    private static final double GRIP_Y = 10;
    // The inside edge is one pixel from the shoulder axis on both standard and slim arms.
    private static final double GRIP_X = 1;

    private KerwanCablePlayerPose() {}

    public static void apply(PlayerModel<?> model, LivingEntity entity, PoseStack poses, float partialTick) {
        if (!(entity instanceof Player player) || !(player instanceof KerwanCablePose cable)) return;
        int phase = cable.racmc$cablePose();
        if (phase != KerwanCablePose.GRAB && phase != KerwanCablePose.SLIDE) return;
        float heading = cable.racmc$cableHeading();
        if (!Float.isFinite(heading)) return;

        model.rightArm.resetPose();
        model.leftArm.resetPose();
        double crouchOffset = player.isCrouching() ? -2 * player.getScale() / PIXELS : 0;
        var fit = fit(player.getScale(), crouchOffset, model.rightArm.x, model.rightArm.y);
        model.rightArm.setRotation(fit.pitch(), 0, fit.rightRoll());
        model.leftArm.setRotation(fit.pitch(), 0, -fit.rightRoll());
        model.rightLeg.setRotation(-.35f, 0, 0);
        model.leftLeg.setRotation(phase == KerwanCablePose.GRAB ? -.68f : -.22f, 0, 0);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightPants.copyFrom(model.rightLeg);
        model.leftPants.copyFrom(model.leftLeg);

        float turn = Mth.wrapDegrees(heading - Mth.rotLerp(partialTick, player.yBodyRotO, player.yBodyRot));
        model.head.yRot -= turn * Mth.DEG_TO_RAD;
        model.hat.copyFrom(model.head);
        poses.mulPose(Axis.YP.rotationDegrees(turn));
        poses.translate(0, fit.drop(), 0);
    }

    record Fit(float pitch, float rightRoll, double drop) {}

    static Fit fit(float playerScale, double renderOffsetY, float shoulderX, float shoulderY) {
        double pixelsPerBlock = PIXELS / (PLAYER_RENDER_SCALE * playerScale);
        double gripZ = -KerwanCableLayout.HAND_FORWARD * pixelsPerBlock;
        double pitch = -Math.PI - Math.asin(gripZ / GRIP_Y);
        double rotatedY = GRIP_Y * Math.cos(pitch);
        double dx = -shoulderX;
        double dy = -Math.sqrt(GRIP_X * GRIP_X + rotatedY * rotatedY - dx * dx);
        double roll = Math.atan2(dy, dx) - Math.atan2(rotatedY, GRIP_X);
        double anchorY = MODEL_ORIGIN * PIXELS - (KerwanCableLayout.HAND_RISE - renderOffsetY) * pixelsPerBlock;
        return new Fit((float) pitch, (float) roll, (anchorY - shoulderY - dy) / PIXELS);
    }
}
