package com.github.giannigr.racmc.presentation.client.hoverboard;

import com.github.giannigr.racmc.gameplay.hoverboard.Rac1Hoverboard;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Presentation fit shared by the tracked board, native player, and race rival display. */
public final class HoverboardVisuals {
    static final float ENLARGEMENT = 1.25F;
    static final float RETAIL_SCALE = 0.75F * ENLARGEMENT;
    // Keep the enlarged neutral deck above level support at maximum visual bank.
    private static final float MAX_BANK = 7F;
    // Air clips may dip below the neutral deck near takeoff and landing.
    static final double AIR_POSE_CLEARANCE = .30;
    public static final float PLAYER_STANCE_YAW = 85F;

    public enum RivalModel { RETAIL, MIRRORED_RETAIL, FALLBACK }

    public static AABB rivalCullingBox(Vec3 feet) {
        return new AABB(feet.x - 1.25, feet.y - .35, feet.z - 1.25,
                feet.x + 1.25, feet.y + 2.25, feet.z + 1.25);
    }

    /** Input pose is at board feet. The fallback stays in board-local axes. */
    public static void poseRival(PoseStack pose, float yaw, float bank, RivalModel model) {
        poseDeck(pose, yaw, bank);
        if (model == RivalModel.FALLBACK) {
            poseFallback(pose);
        } else {
            poseRetail(pose, model == RivalModel.MIRRORED_RETAIL);
            // Center the sampled class-717 sole envelope on the deck; reflect its lateral
            // correction together with the rig. The source bottom sits slightly below its origin.
            pose.translate(-.10, .0044, .048);
        }
    }

    static void poseDeck(PoseStack pose, float yaw, float bank) {
        pose.mulPose(Axis.YP.rotationDegrees(-yaw));
        pose.translate(0, Rac1Hoverboard.DECK_HEIGHT, 0);
        pose.mulPose(Axis.ZP.rotationDegrees(visualBank(bank)));
    }

    static void poseRetail(PoseStack pose, boolean mirrored) {
        pose.mulPose(Axis.YP.rotationDegrees(-90)); // Retail +X is Minecraft board-local +Z.
        pose.scale(RETAIL_SCALE, RETAIL_SCALE, mirrored ? -RETAIL_SCALE : RETAIL_SCALE);
    }

    static void poseFallback(PoseStack pose) {
        pose.scale(ENLARGEMENT, ENLARGEMENT, ENLARGEMENT);
    }

    /** The native player's render origin is already elevated to deck height. */
    public static void posePlayerBank(PoseStack pose, float yaw, float bank) {
        pose.mulPose(Axis.YP.rotationDegrees(-yaw));
        pose.mulPose(Axis.ZP.rotationDegrees(visualBank(bank)));
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
    }

    public static void posePlayerLegs(ModelPart left, ModelPart right) {
        left.xRot = .04F;
        right.xRot = -.07F;
        // The extra vanilla armor thickness needs a slightly tighter, more crosswise stance.
        left.zRot = -.16F;
        right.zRot = .16F;
        left.yRot = -.13F;
        right.yRot = .18F;
    }

    private static float visualBank(float bank) {
        // The native simulation peaks at 18 degrees; keep the presentation proportional.
        return Mth.clamp(bank * (MAX_BANK / 18F), -MAX_BANK, MAX_BANK);
    }

    private HoverboardVisuals() {}
}
