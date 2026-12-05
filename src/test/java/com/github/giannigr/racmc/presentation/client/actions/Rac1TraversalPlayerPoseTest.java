package com.github.giannigr.racmc.presentation.client.actions;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.actions.WrenchSteveRig;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Channel;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Frame;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Grip;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Phase;
import com.github.giannigr.racmc.gameplay.collision.Rac1MovingLedge;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.traversal.walljump.WallJumpClient;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.UUID;
import net.minecraft.client.model.HumanoidModel.ArmPose;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class Rac1TraversalPlayerPoseTest {
    private static final ResourceLocation KERWAN = ResourceLocation.parse("racmc:kerwan");
    private static final UUID ACTOR = new UUID(0, 1);
    private static final Vec3 FEET = new Vec3(4, 70, 8);

    @Test
    void standardAndSlimHandsSettleOnTheLipAtDifferentBodyYawsAndRenderOffsets() {
        for (boolean slim : new boolean[]{false, true}) {
            for (float yaw : new float[]{0, 100, -130}) {
                var outward = new Vec3(1, 0, 0);
                var lip = FEET.add(outward.scale(-.3375)).add(0, 1.0725, 0);
                var grip = grip(FEET, null, lip, outward, 0x21, 0);
                var model = model(slim);
                var renderFeet = FEET.add(.03, -.14, .01);
                var root = Rac1TraversalPlayerPose.ledge(model, renderFeet, yaw, 1, grip);
                assertNotNull(root);
                var matrix = WrenchSteveRig.world(renderFeet.x, renderFeet.y, renderFeet.z, yaw).mul(root);
                assertOnLip(matrix, model.rightArm, lip, outward);
                assertOnLip(matrix, model.leftArm, lip, outward);
                assertEquals(model.rightArm.storePose().xRot, model.rightSleeve.storePose().xRot);
            }
        }
    }

    @Test
    void catchSettlesAndOppositeShimmyLeadHandsLeaveTheLipWhileTrailingHandsStayOnIt() {
        var outward = new Vec3(0, 0, -1);
        var lip = FEET.add(0, 1.0725, .3375);
        var moving = new Rac1MovingLedge.Stamp(new Rac1MovingLedge.Key(KERWAN, 2, ACTOR), 7, new Vec3(2, 3, 4));
        var early = model(false);
        var settled = model(false);
        Rac1TraversalPlayerPose.ledge(early, FEET, 0, 1, grip(FEET, null, lip, outward, 0x20, 1));
        Rac1TraversalPlayerPose.ledge(settled, FEET, 0, 1, grip(FEET, null, lip, outward, 0x21, 0));
        assertNotEquals(settled.rightArm.xRot, early.rightArm.xRot);
        assertTrue(Math.abs(early.rightLeg.xRot) > Math.abs(settled.rightLeg.xRot));
        for (int sequence : new int[]{0x24, 0x25}) {
            var model = model(true);
            var grip = grip(FEET, moving, lip, outward, sequence, 8);
            var root = Rac1TraversalPlayerPose.ledge(model, FEET, 0, 1, grip);
            assertNotNull(root);
            var matrix = WrenchSteveRig.world(FEET.x, FEET.y, FEET.z, 0).mul(root);
            var trailing = sequence == 0x24 ? model.rightArm : model.leftArm;
            var leading = sequence == 0x24 ? model.leftArm : model.rightArm;
            assertOnLip(matrix, trailing, lip, outward);
            assertTrue(palm(matrix, leading).y > lip.y + .02);
        }
    }

    @Test
    void wallMirrorsCompressAndPushThenScopedRestoreCleansPartsAndPreservesItemArmEligibility() {
        var right = model(false);
        var left = model(false);
        var neutral = model(false);
        var saved = WrenchModelPoseSnapshot.capture(right);
        Rac1TraversalPlayerPose.wall(right, new WallJumpClient.Pose(1, 9, false));
        Rac1TraversalPlayerPose.wall(left, new WallJumpClient.Pose(-1, 9, false));
        Rac1TraversalPlayerPose.wall(neutral, new WallJumpClient.Pose(0, 9, false));
        assertEquals(right.rightArm.xRot, left.leftArm.xRot);
        assertEquals(right.rightArm.zRot, -left.leftArm.zRot);
        assertEquals(right.rightLeg.xRot, left.leftLeg.xRot);
        assertEquals(neutral.rightArm.xRot, neutral.leftArm.xRot);
        assertNotEquals(right.rightArm.xRot, right.leftArm.xRot);
        Rac1TraversalPlayerPose.wall(right, new WallJumpClient.Pose(1, 12, true));
        assertTrue(right.rightLeg.xRot > 0);
        saved.restore();
        assertEquals(0, right.rightLeg.xRot);
        assertEquals(0, right.rightPants.xRot);
        assertEquals(0, right.body.zRot);
        assertEquals(0, right.jacket.zRot);
        assertTrue(Rac1TraversalPlayerPose.freeArm(ArmPose.ITEM));
        assertTrue(Rac1TraversalPlayerPose.freeArm(ArmPose.EMPTY));
        assertFalse(Rac1TraversalPlayerPose.freeArm(ArmPose.BLOCK));
        assertFalse(Rac1TraversalPlayerPose.freeArm(ArmPose.BOW_AND_ARROW));
    }

    @Test
    void impossibleFitLeavesVanillaModelUntouched() {
        var model = model(false);
        model.leftArm.xRot = .34f;
        var grip = grip(FEET, null, FEET.add(0, 2, -1), new Vec3(0, 0, -1), 0x21, 0);
        assertNull(Rac1TraversalPlayerPose.ledge(model, FEET, 0, 1, grip));
        assertEquals(.34f, model.leftArm.xRot);
        assertEquals(0, model.rightArm.xRot);
    }

    private static PlayerModel<?> model(boolean slim) {
        return new PlayerModel<>(LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim),
                64, 64).bakeRoot(), slim);
    }

    private static Grip grip(Vec3 feet, Rac1MovingLedge.Stamp stamp, Vec3 lip, Vec3 outward, int sequence, int key) {
        var frame = new Frame(1, ACTOR, KERWAN, new NovalisCollisionIdentity(2, "a".repeat(64)),
                1, 60, 2, Phase.HOLD, feet, false);
        return new Grip(frame, Channel.SHIMMY, stamp, 182, sequence, key,
                stamp == null ? lip : lip.subtract(stamp.pivot()), outward);
    }

    private static Vector3f palm(Matrix4f root, ModelPart arm) {
        var poses = new PoseStack();
        poses.mulPose(root);
        arm.translateAndRotate(poses);
        return poses.last().pose().transformPosition(new Vector3f(0, Rac1TraversalPlayerPose.PALM_REACH, 0));
    }

    private static void assertOnLip(Matrix4f matrix, ModelPart arm, Vec3 lip, Vec3 outward) {
        var palm = palm(matrix, arm);
        assertEquals(lip.y, palm.y, 1e-5);
        assertEquals(0, new Vec3(palm.x, palm.y, palm.z).subtract(lip).dot(outward), 1e-5);
    }
}
