package com.github.giannigr.racmc.presentation.client.actions;

import com.github.giannigr.racmc.gameplay.actions.WrenchSteveRig;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankCapability;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Grip;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotNetwork;
import com.github.giannigr.racmc.gameplay.traversal.walljump.WallJumpClient;
import com.github.giannigr.racmc.gameplay.weapons.doom.GloveOfDoomItem;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveItem;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCablePose;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksSlide;
import com.github.giannigr.racmc.presentation.client.clank.Rac1ClankClient;
import com.github.giannigr.racmc.presentation.client.clank.Rac1ClankPrediction;
import com.github.giannigr.racmc.presentation.client.doom.DoomClient;
import com.github.giannigr.racmc.presentation.client.mine.MineGloveClient;
import com.github.giannigr.racmc.presentation.client.walloper.WalloperClient;
import com.github.giannigr.racmc.presentation.collision.Rac1LedgeMirror;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel.ArmPose;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Source-timed traversal beats retargeted to Minecraft's rigid limbs; no original joint channels. */
final class Rac1TraversalPlayerPose {
    // Both stock arm cubes end 10 px below the actual shoulder pivot (including the slim rig).
    static final float PALM_REACH = 10 / 16f;

    private Rac1TraversalPlayerPose() {}

    static @Nullable Matrix4f apply(Player player, PlayerModel<?> model, float partial) {
        var client = Minecraft.getInstance();
        if (!(player instanceof LocalPlayer local) || client.player != local || client.screen != null
                || !player.isAlive() || player.onGround() || player.getPose() != Pose.STANDING || player.isPassenger()
                || player.isUsingItem() || model.attackTime > 0 || !freeArm(model.leftArmPose) || !freeArm(model.rightArmPose)
                || KerwanCablePose.of(player) != KerwanCablePose.IDLE || SwingshotNetwork.ownsClientTravel(local)
                || WaterworksSlide.suppressBasinContact(player) || Rac1ClankPrediction.movedThisTick(local)) return null;
        var grip = Rac1LedgeMirror.visibleGrip(local);
        var wall = grip == null ? WallJumpClient.visiblePose(local) : null;
        if (grip == null && wall == null) return null;
        var clank = Rac1ClankClient.view(player.getUUID());
        if ((clank != null && clank.action() != Rac1ClankCapability.Action.IDLE
                && Rac1ClankClient.fresh(player.getUUID(), player.level().getGameTime()))
                || weaponTakesPose(player, partial)) return null;
        if (grip != null) {
            float nativeYaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot);
            return ledge(model, player.getPosition(partial), nativeYaw, player.getScale(), grip);
        }
        wall(model, wall);
        return null;
    }

    static boolean freeArm(ArmPose pose) {
        return pose == ArmPose.EMPTY || pose == ArmPose.ITEM;
    }

    private static boolean weaponTakesPose(Player player, float partial) {
        if (WalloperClient.takesPose(player, partial)) return true;
        var item = player.getMainHandItem().getItem();
        if (item instanceof MineGloveItem) {
            return MineGloveClient.recovery(player, partial) > 0 || MineGloveClient.windup(player, partial) > 0;
        }
        if (item instanceof GloveOfDoomItem) {
            var motion = DoomClient.motion(player, partial);
            return motion.back() > 0 || motion.cast() > 0 || motion.follow() > 0;
        }
        return false;
    }

    static @Nullable Matrix4f ledge(PlayerModel<?> model, Vec3 renderFeet, float nativeYaw, float scale, Grip grip) {
        float yaw = (float) Math.toDegrees(Math.atan2(grip.outward().x, -grip.outward().z));
        if (!Float.isFinite(scale) || scale <= 0) return null;
        // The translating ledge is drawn at the installed provider position as well.
        var lip = grip.worldLip().subtract(renderFeet);
        var nativeFrame = WrenchSteveRig.world(0, 0, 0, nativeYaw, scale, false);
        var facing = WrenchSteveRig.world(0, 0, 0, yaw, scale, false);
        var point = new Matrix4f(facing).invert().transformPosition(new Vector3f((float) lip.x, (float) lip.y, (float) lip.z));
        var right = shoulder(model.rightArm);
        var left = shoulder(model.leftArm);
        int side = shimmySide(grip.sequence());
        float stride = side == 0 ? 0 : (float) Math.sin(Math.PI * (grip.key() - 1) / 14);
        var fit = fitGrip(point, right, left, side, stride);
        if (fit == null) return null;

        float catchWeight = grip.sequence() == 0x20 ? grip.key() / 13f : 1;
        float reach = .65f + .35f * catchWeight;
        var shift = new Vector3f(fit.shift()).mul(reach);
        var unusedShift = new Vector3f(fit.shift()).sub(shift);
        aim(model.rightArm, fit.right().add(unusedShift), reach);
        aim(model.leftArm, fit.left().add(unusedShift), reach);
        float tuck = .52f - .29f * catchWeight;
        model.rightLeg.setRotation(-tuck - (side == 1 ? .35f * stride : 0), 0, -.10f * stride);
        model.leftLeg.setRotation(-tuck - (side == -1 ? .35f * stride : 0), 0, .10f * stride);
        model.body.setRotation(.10f * (1 - catchWeight), .17f * side * stride, 0);
        model.jacket.copyFrom(model.body);
        model.head.yRot -= Mth.wrapDegrees(yaw - nativeYaw) * Mth.DEG_TO_RAD;
        model.hat.copyFrom(model.head);
        copyLimbs(model);
        return nativeFrame.invert().mul(facing).translate(shift);
    }

    private static int shimmySide(int sequence) {
        return switch (sequence) {
            case 0x24 -> -1;
            case 0x25 -> 1;
            default -> 0;
        };
    }

    private record Fit(Vector3f shift, Vector3f right, Vector3f left) {}

    private static @Nullable Fit fitGrip(Vector3f lip, Vector3f right, Vector3f left, int side, float stride) {
        var planted = side == 1 ? left : right;
        // Render-only drop puts the shoulders under the lip. Native palm axes remain one stock arm long.
        float depth = Mth.clamp(planted.z - lip.z, .26f, .49f);
        float rise = (float) Math.sqrt(PALM_REACH * PALM_REACH - depth * depth);
        var shift = new Vector3f(lip.x - (right.x + left.x) / 2, lip.y - planted.y + rise, lip.z - planted.z + depth);
        if (!shift.isFinite() || Math.abs(shift.x) > .3f || Math.abs(shift.y) > .88f || Math.abs(shift.z) > .36f) return null;
        var rightAim = new Vector3f(0, -rise + planted.y - right.y, -depth + planted.z - right.z);
        var leftAim = new Vector3f(0, -rise + planted.y - left.y, -depth + planted.z - left.z);
        if (side == 1) rightAim.add(-.19f * stride, -.12f * stride, .12f * stride);
        if (side == -1) leftAim.add(.19f * stride, -.12f * stride, .12f * stride);
        return new Fit(shift, rightAim, leftAim);
    }

    private static Vector3f shoulder(ModelPart arm) {
        return new Vector3f(arm.x / 16, arm.y / 16, arm.z / 16);
    }

    private static void aim(ModelPart part, Vector3f direction, float weight) {
        if (direction.lengthSquared() < 1e-8f) return;
        var target = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), direction.normalize());
        var rotation = new Quaternionf().rotationZYX(part.zRot, part.yRot, part.xRot).slerp(target, weight);
        var euler = rotation.getEulerAnglesZYX(new Vector3f());
        part.setRotation(euler.x, euler.y, euler.z);
    }

    static void wall(PlayerModel<?> model, WallJumpClient.Pose pose) {
        float weight = pose.pushingOff() ? Mth.clamp((20 - pose.age()) / 8f, 0, 1)
                : Mth.clamp((pose.age() + 2) / 7f, 0, 1);
        boolean right = pose.side() >= 0;
        boolean left = pose.side() <= 0;
        wallLimbs(model.rightArm, model.rightLeg, right, 1, pose.pushingOff(), weight);
        wallLimbs(model.leftArm, model.leftLeg, left, -1, pose.pushingOff(), weight);
        model.body.yRot = Mth.lerp(weight, model.body.yRot, pose.side() * (pose.pushingOff() ? -.26f : .23f));
        model.body.zRot = Mth.lerp(weight, model.body.zRot, pose.side() * (pose.pushingOff() ? -.18f : .19f));
        model.jacket.copyFrom(model.body);
        copyLimbs(model);
    }

    private static void wallLimbs(ModelPart arm, ModelPart leg, boolean near, int sign, boolean push, float weight) {
        var reach = near ? new Vector3f(-sign * (push ? .94f : .72f), push ? .18f : -.22f, push ? -.14f : -.42f)
                : new Vector3f(-sign * .13f, .86f, -.32f);
        aim(arm, reach, weight);
        float legPitch = near ? (push ? .18f : -.92f) : -.34f;
        leg.setRotation(Mth.lerp(weight, leg.xRot, legPitch), Mth.lerp(weight, leg.yRot, 0),
                Mth.lerp(weight, leg.zRot, near ? sign * .22f : 0));
    }

    private static void copyLimbs(PlayerModel<?> model) {
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightPants.copyFrom(model.rightLeg);
        model.leftPants.copyFrom(model.leftLeg);
    }
}
