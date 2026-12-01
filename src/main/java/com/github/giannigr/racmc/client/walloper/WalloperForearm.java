package com.github.giannigr.racmc.client.walloper;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.world.entity.player.PlayerModelPart;

/** Reuses the native skin arm and sleeve UVs in the separate hand camera. */
final class WalloperForearm {
    private static PlayerModel<AbstractClientPlayer> standard, slim;

    private WalloperForearm() {}

    static void clear() { standard = slim = null; }

    static void draw(AbstractClientPlayer player, boolean left, PoseStack poses,
                     MultiBufferSource buffers, int light, int overlay) {
        var skin = player.getSkin();
        boolean narrow = skin.model() == PlayerSkin.Model.SLIM;
        var model = model(narrow);
        poses.pushPose();
        try {
            poses.mulPose(WalloperView.firstPersonArm(left, narrow));
            var skinType = RenderType.entitySolid(skin.texture());
            (left ? model.leftArm : model.rightArm).render(poses, buffers.getBuffer(skinType), light, overlay);
            if (buffers instanceof MultiBufferSource.BufferSource source) source.endBatch(skinType);
            if (player.isModelPartShown(left ? PlayerModelPart.LEFT_SLEEVE : PlayerModelPart.RIGHT_SLEEVE)) {
                var sleeveType = RenderType.entityTranslucent(skin.texture());
                (left ? model.leftSleeve : model.rightSleeve).render(poses, buffers.getBuffer(sleeveType), light, overlay);
                if (buffers instanceof MultiBufferSource.BufferSource source) source.endBatch(sleeveType);
            }
        } finally {
            poses.popPose();
        }
    }

    private static PlayerModel<AbstractClientPlayer> model(boolean narrow) {
        var result = narrow ? slim : standard;
        if (result != null) return result;
        var layer = narrow ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER;
        result = new PlayerModel<>(Minecraft.getInstance().getEntityModels().bakeLayer(layer), narrow);
        for (ModelPart arm : new ModelPart[]{result.leftArm, result.rightArm, result.leftSleeve, result.rightSleeve}) {
            arm.setPos(0, 0, 0);
            arm.setRotation(0, 0, 0);
        }
        if (narrow) slim = result;
        else standard = result;
        return result;
    }
}
