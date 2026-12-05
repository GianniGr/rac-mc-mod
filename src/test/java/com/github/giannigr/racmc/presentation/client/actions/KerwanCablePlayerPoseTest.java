package com.github.giannigr.racmc.presentation.client.actions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableLayout;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class KerwanCablePlayerPoseTest {
    @Test
    void nativeStandardAndSlimGripEdgesMeetTheRailAtAnyBodyHeading() {
        for (boolean slim : new boolean[]{false, true}) {
            var model = new PlayerModel<>(LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim),
                    64, 64).bakeRoot(), slim);
            var fit = KerwanCablePlayerPose.fit(1, 0, model.rightArm.x, model.rightArm.y);
            model.rightArm.setRotation(fit.pitch(), 0, fit.rightRoll());
            model.leftArm.setRotation(fit.pitch(), 0, -fit.rightRoll());
            for (float heading : new float[]{103.154764f, 3.235748f, -100.421581f}) {
                for (float bodyYaw : new float[]{heading, heading + 90, heading - 180}) {
                    var root = new PoseStack();
                    root.mulPose(Axis.YP.rotationDegrees(180 - bodyYaw));
                    root.scale(-.9375f, -.9375f, .9375f);
                    root.translate(0, -1.501f, 0);
                    root.mulPose(Axis.YP.rotationDegrees(heading - bodyYaw));
                    root.translate(0, fit.drop(), 0);
                    var anchor = new Vector3f(
                            (float) (-Math.sin(Math.toRadians(heading)) * KerwanCableLayout.HAND_FORWARD),
                            (float) KerwanCableLayout.HAND_RISE,
                            (float) (Math.cos(Math.toRadians(heading)) * KerwanCableLayout.HAND_FORWARD));
                    for (int side : new int[]{1, -1}) {
                        root.pushPose();
                        (side == 1 ? model.rightArm : model.leftArm).translateAndRotate(root);
                        var grip = root.last().pose().transformPosition(new Vector3f(side / 16f, 10 / 16f, 0));
                        assertEquals(0, anchor.distance(grip), 1e-6);
                        root.popPose();
                    }
                    assertTrue(root.last().pose().transformPosition(new Vector3f()).y < anchor.y);
                }
            }
        }
    }
}
