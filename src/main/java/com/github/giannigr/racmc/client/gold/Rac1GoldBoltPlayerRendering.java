package com.github.giannigr.racmc.client.gold;

import com.github.giannigr.racmc.client.actions.WrenchModelPoseSnapshot;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Per-draw native model state. This never changes the entity's pose, look or position. */
public final class Rac1GoldBoltPlayerRendering {
    private static Scope active;
    private static PlayerModel<AbstractClientPlayer> firstClassic;
    private static PlayerModel<AbstractClientPlayer> firstSlim;

    private Rac1GoldBoltPlayerRendering() {}

    public static void render(LivingEntity entity, Object model, float yaw, float partial, PoseStack poses,
                              MultiBufferSource buffers, int light, Operation<Void> nativeRender) {
        PlayerModel<?> playerModel = model instanceof PlayerModel<?> player ? player : null;
        if (playerModel == null && active == null) {
            nativeRender.call(entity, yaw, partial, poses, buffers, light);
            return;
        }
        var stage = playerModel == null ? null : Rac1GoldBoltClient.moment(entity, partial);
        renderScoped(entity, playerModel, stage == null ? null : stage.pose(),
                stage == null ? 0 : stage.scene().bodyYaw(), stage == null ? 0 : stage.weight(),
                () -> nativeRender.call(entity, yaw, partial, poses, buffers, light));
    }

    static void renderScoped(Object entity, PlayerModel<?> model, Rac1GoldBoltPose.Pose pose,
                             float yaw, float weight, Runnable nativeRender) {
        Scope previous = active;
        WrenchModelPoseSnapshot enclosingParts = null;
        if (previous != null && previous.model == model && previous.nativeParts != null) {
            enclosingParts = WrenchModelPoseSnapshot.capture(model);
            previous.nativeParts.restore();
        }
        active = pose == null || weight <= 0 ? null : new Scope(entity, model, pose, yaw, weight);
        try {
            nativeRender.run();
        } finally {
            if (active != null && active.nativeParts != null) active.nativeParts.restore();
            if (enclosingParts != null) enclosingParts.restore();
            active = previous;
        }
    }

    public static float bodyYaw(float nativeYaw) {
        if (active == null) return nativeYaw;
        float yaw = Mth.rotLerp(active.weight, nativeYaw, active.bodyYaw);
        active.yawDelta = Mth.wrapDegrees(yaw - nativeYaw) * Mth.DEG_TO_RAD;
        return yaw;
    }

    public static void apply(Object entity) {
        var scope = active;
        if (scope == null || scope.actor != entity || scope.nativeParts != null) return;
        var model = scope.model;
        var pose = scope.pose;
        float weight = scope.weight;
        scope.nativeParts = WrenchModelPoseSnapshot.capture(model);
        blend(model.body, pose.body(), pose.body().rotation(), weight);
        blend(model.rightLeg, pose.rightLeg(), pose.rightLeg().rotation(), weight);
        blend(model.leftLeg, pose.leftLeg(), pose.leftLeg().rotation(), weight);
        blend(model.rightArm, pose.rightArm(), pose.rightArm().rotation(), weight);
        blend(model.leftArm, pose.leftArm(), pose.leftArm().rotation(), weight);
        model.head.yRot -= scope.yawDelta;
        var head = new Quaternionf(pose.head().rotation())
                .rotateY(Math.clamp(model.head.yRot, -1.25f, 1.25f))
                .rotateX(Math.clamp(model.head.xRot, -1.2f, 1.2f));
        blend(model.head, pose.head(), head, weight);
        model.hat.copyFrom(model.head);
        model.jacket.copyFrom(model.body);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightPants.copyFrom(model.rightLeg);
        model.leftPants.copyFrom(model.leftLeg);
    }

    private static void blend(ModelPart part, Rac1GoldBoltPose.Part target, Quaternionf rotation, float weight) {
        var pivot = target.pivot();
        part.setPos(Mth.lerp(weight, part.x, pivot.x), Mth.lerp(weight, part.y, pivot.y),
                Mth.lerp(weight, part.z, pivot.z));
        var euler = new Quaternionf().rotationZYX(part.zRot, part.yRot, part.xRot)
                .slerp(rotation, weight).getEulerAnglesZYX(new Vector3f());
        part.setRotation(euler.x, euler.y, euler.z);
    }

    public static float heldScale(Object entity) {
        return active == null || active.actor != entity ? 1 : 1 - active.weight;
    }

    public static boolean takesPose(LivingEntity entity, float partial) {
        var moment = Rac1GoldBoltClient.moment(entity, partial);
        return moment != null && moment.weight() > 0;
    }

    public static void firstPersonHands(LocalPlayer player, float partial, PoseStack poses,
                                        MultiBufferSource.BufferSource buffers, int light, Operation<Void> nativeHands) {
        var moment = Rac1GoldBoltClient.moment(player, partial);
        float weight = moment == null ? 0 : moment.weight();
        if (weight >= .98f) return;
        if (weight <= 0) {
            nativeHands.call(partial, poses, buffers, player, light);
            return;
        }
        poses.pushPose();
        try {
            poses.translate(0, -1.55 * weight, 0);
            nativeHands.call(partial, poses, buffers, player, light);
        } finally {
            poses.popPose();
        }
    }

    static void firstPersonArms(RenderLevelStageEvent event, Rac1GoldBoltClient.Moment moment) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || player.isInvisible() || event.getCamera().getEntity() != player
                || !mc.options.getCameraType().isFirstPerson() || mc.options.hideGui || moment.weight() <= 0) return;
        boolean slim = slim(player);
        PlayerModel<AbstractClientPlayer> model = firstModel(mc, slim);
        blend(model.rightArm, moment.pose().rightArm(), moment.pose().rightArm().rotation(), 1);
        blend(model.leftArm, moment.pose().leftArm(), moment.pose().leftArm().rotation(), 1);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        Vec3 origin = moment.scene().feet().subtract(event.getCamera().getPosition());
        var poses = event.getPoseStack();
        poses.pushPose();
        try {
            // Same feet and stage yaw as the bolt, in the depth-tested world pass. The camera can
            // look past either arm. Lower the world arms while the ordinary view model returns.
            poses.translate(origin.x, origin.y - .48 * (1 - moment.weight()), origin.z);
            poses.mulPose(Axis.YP.rotationDegrees(180 - moment.scene().bodyYaw()));
            float scale = Rac1GoldBoltPose.PLAYER_RENDER_SCALE * player.getScale();
            poses.scale(-scale, -scale, scale);
            poses.translate(0, -Rac1GoldBoltPose.MODEL_ORIGIN_Y, 0);
            MultiBufferSource buffers = mc.renderBuffers().bufferSource();
            var skin = player.getSkin().texture();
            int light = mc.getEntityRenderDispatcher().getPackedLightCoords(player, moment.partial());
            var arms = buffers.getBuffer(RenderType.entitySolid(skin));
            model.rightArm.render(poses, arms, light, OverlayTexture.NO_OVERLAY);
            model.leftArm.render(poses, arms, light, OverlayTexture.NO_OVERLAY);
            var sleeves = buffers.getBuffer(RenderType.entityTranslucent(skin));
            if (player.isModelPartShown(PlayerModelPart.RIGHT_SLEEVE)) {
                model.rightSleeve.render(poses, sleeves, light, OverlayTexture.NO_OVERLAY);
            }
            if (player.isModelPartShown(PlayerModelPart.LEFT_SLEEVE)) {
                model.leftSleeve.render(poses, sleeves, light, OverlayTexture.NO_OVERLAY);
            }
        } finally {
            poses.popPose();
        }
    }

    static boolean slim(AbstractClientPlayer player) {
        return player.getSkin().model() == PlayerSkin.Model.SLIM;
    }

    private static PlayerModel<AbstractClientPlayer> firstModel(Minecraft mc, boolean slim) {
        if (slim) {
            if (firstSlim == null) firstSlim = new PlayerModel<>(mc.getEntityModels().bakeLayer(ModelLayers.PLAYER_SLIM), true);
            return firstSlim;
        }
        if (firstClassic == null) firstClassic = new PlayerModel<>(mc.getEntityModels().bakeLayer(ModelLayers.PLAYER), false);
        return firstClassic;
    }

    static void reload() {
        firstClassic = firstSlim = null;
    }

    private static final class Scope {
        final Object actor;
        final PlayerModel<?> model;
        final Rac1GoldBoltPose.Pose pose;
        final float bodyYaw;
        final float weight;
        float yawDelta;
        WrenchModelPoseSnapshot nativeParts;

        Scope(Object actor, PlayerModel<?> model, Rac1GoldBoltPose.Pose pose, float bodyYaw, float weight) {
            this.actor = actor;
            this.model = model;
            this.pose = pose;
            this.bodyYaw = bodyYaw;
            this.weight = weight;
        }
    }
}
