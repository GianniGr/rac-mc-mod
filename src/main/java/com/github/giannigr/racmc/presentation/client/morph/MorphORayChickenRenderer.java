package com.github.giannigr.racmc.presentation.client.morph;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.gameplay.weapons.morph.MorphORayChicken;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ChickenRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.animal.Chicken;

final class MorphORayChickenRenderer extends ChickenRenderer {
    private static final Rac1ItemTextureLease<ResourceLocation> TEXTURES =
            Rac1ImportedItemDrawing.textures("morph_o_ray_chicken");

    MorphORayChickenRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    static void clear() {
        TEXTURES.clear();
    }

    @Override public void render(Chicken chicken, float yaw, float partial, PoseStack poses,
                                 MultiBufferSource buffers, int light) {
        var media = MorphORayResources.get(true);
        if (media == null || chicken.isInvisible() || chicken.hasCustomName() || chicken.isLeashed()
                || chicken.isCurrentlyGlowing() || chicken.deathTime > 0) {
            super.render(chicken, yaw, partial, poses, buffers, light);
            return;
        }
        var art = media.chicken();
        int sequence = chicken.walkAnimation.speed(partial) > .05f ? 3 : 0;
        var animation = art.animations()[Math.min(art.animations().length - 1, sequence)];
        float time = (chicken.tickCount + partial) / 20f;
        float[] vertices = new float[art.mesh().positions().length], normals = new float[vertices.length];
        var skin = Rac1AnimationEvaluator.evaluate(art.skeleton(), animation, time, 1);
        Rac1AnimationEvaluator.pose(art.mesh(), skin, vertices, normals);
        var textures = TEXTURES.get(media, Rac1ImportedItemDrawing.epoch(), art.textures())
                .toArray(ResourceLocation[]::new);
        poses.pushPose();
        try {
            poses.mulPose(Axis.YP.rotationDegrees(-90 - Mth.rotLerp(partial, chicken.yBodyRotO, chicken.yBodyRot)));
            float scale = chicken instanceof MorphORayChicken converted && converted.isGold()
                    ? .95f * converted.getScale() : .95f;
            poses.scale(scale, scale, scale);
            Rac1MeshRenderer.render(poses, buffers, art.mesh(), vertices, normals, textures, light, false);
        } finally {
            poses.popPose();
        }
    }
}
