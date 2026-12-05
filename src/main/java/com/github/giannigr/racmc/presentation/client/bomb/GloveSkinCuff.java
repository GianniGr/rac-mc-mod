package com.github.giannigr.racmc.presentation.client.bomb;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.world.entity.HumanoidArm;

/** Reuses the Bomb Glove's vanilla arm/sleeve UV clip at other fitted glove openings. */
public final class GloveSkinCuff {
    private GloveSkinCuff() {}

    /** Native arm pixels: axial cutoff, center offset, and taper of the last two pixels. */
    public record Profile(float cutY, float offsetX, float offsetZ, float width, float depth) {
        BombGloveCuff.Vertex seat(BombGloveCuff.Vertex v, float centerX) {
            return new BombGloveCuff.Vertex(centerX + offsetX + (v.x() - centerX) * width,
                    cutY, offsetZ + v.z() * depth, v.u(), v.v());
        }
    }

    public static final class Prepared {
        private final ModelPart arm;
        private final ModelPart sleeve;
        private final BombGloveArmMask.UpperArm skin;
        private final BombGloveArmMask.UpperArm wear;

        private Prepared(ModelPart arm, ModelPart sleeve, BombGloveArmMask.UpperArm skin,
                         BombGloveArmMask.UpperArm wear) {
            this.arm = arm;
            this.sleeve = sleeve;
            this.skin = skin;
            this.wear = wear;
        }

        public BombGloveRenderScope.SkinMask mask() { return new BombGloveRenderScope.SkinMask(arm, sleeve); }

        public void draw(PoseStack poses, VertexConsumer target, int light, int overlay, int color) {
            skin.draw(arm, poses, target, light, overlay, color);
            wear.draw(sleeve, poses, target, light, overlay, color);
        }
    }

    public static Prepared prepare(PlayerModel<?> model, HumanoidArm hand, boolean slim, Profile profile) {
        if (profile == null) return null;
        boolean left = hand == HumanoidArm.LEFT;
        var fit = slim ? (left ? BombGloveCuff.ArmFit.SLIM_LEFT : BombGloveCuff.ArmFit.SLIM_RIGHT)
                : (left ? BombGloveCuff.ArmFit.STANDARD_LEFT : BombGloveCuff.ArmFit.STANDARD_RIGHT);
        var arm = left ? model.leftArm : model.rightArm;
        var sleeve = left ? model.leftSleeve : model.rightSleeve;
        var skin = BombGloveArmMask.prepare(arm, fit, false, profile.cutY(), false, profile);
        var wear = BombGloveArmMask.prepare(sleeve, fit, true, profile.cutY(), false, profile);
        if (skin.isEmpty() || wear.isEmpty() || skin.get().faces().isEmpty()) return null;
        return new Prepared(arm, sleeve, skin.get(), wear.get());
    }
}
