package com.github.giannigr.racmc.client.actions;

import com.github.giannigr.racmc.kerwan.KerwanCablePose;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/** Native hanging presentation for the original grab and slide phases. */
public final class KerwanCablePlayerPose {
    private KerwanCablePlayerPose() {}

    public static void apply(PlayerModel<?> model, LivingEntity entity) {
        if (!(entity instanceof Player player)) return;
        int phase = KerwanCablePose.of(player);
        if (phase != KerwanCablePose.GRAB && phase != KerwanCablePose.SLIDE) return;
        boolean grab = phase == KerwanCablePose.GRAB;
        model.rightArm.setRotation(-2.87f, 0, -.16f);
        model.leftArm.setRotation(grab ? -2.05f : -2.70f, 0, .20f);
        model.rightLeg.setRotation(-.35f, 0, 0);
        model.leftLeg.setRotation(grab ? -.68f : -.22f, 0, 0);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightPants.copyFrom(model.rightLeg);
        model.leftPants.copyFrom(model.leftLeg);
    }
}
