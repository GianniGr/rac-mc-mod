package com.github.giannigr.racmc.presentation.client.mine;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.mine.MineGloveArt;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveMine;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;

public final class MineGloveMineRenderer extends EntityRenderer<MineGloveMine> {
    private static final Rac1ItemTextureLease<ResourceLocation> MINE = Rac1ImportedItemDrawing.textures("mine_glove_projectile");

    public MineGloveMineRenderer(EntityRendererProvider.Context context) { super(context); }

    @Override public ResourceLocation getTextureLocation(MineGloveMine entity) {
        return MissingTextureAtlasSprite.getLocation(); // Required by the dispatch API; never drawn.
    }

    @Override public void render(MineGloveMine mine, float yaw, float partial, PoseStack poses,
                                 MultiBufferSource buffers, int light) {
        var media = MineGloveMedia.get();
        var phase = mine.phase();
        if (media == null || phase == MineGloveMine.Phase.TERMINAL) return;
        float seconds = Math.min(1200, mine.phaseAge() + partial) / 20;
        int sequence = 0;
        var offset = MineGloveClient.launchOffset(mine, partial);
        poses.pushPose();
        try {
            poses.translate(offset.x, offset.y + .23, offset.z);
            poses.scale(.77f, .77f, .77f);
            poses.mulPose(Axis.YP.rotationDegrees(180 - yaw));
            if (phase == MineGloveMine.Phase.FLIGHT) {
                poses.mulPose(Axis.XP.rotation(seconds * 2.4f));
                poses.mulPose(Axis.ZP.rotation(seconds * 1.8f));
            } else if (phase == MineGloveMine.Phase.ARMED) {
                poses.mulPose(Axis.ZP.rotation((float) (.20 * Math.sin(seconds * .524))));
            } else if (phase == MineGloveMine.Phase.SEEKING) {
                poses.translate(0, .10 * Math.abs(Math.sin(seconds * 13.46)), 0);
                var open = media.mine().animations()[1].times();
                float deploy = open[open.length - 1];
                sequence = seconds <= deploy ? 1 : 2;
                if (sequence == 2) seconds -= deploy;
            }
            mesh(media, sequence, seconds, poses, buffers, light);
        } finally {
            poses.popPose();
        }
    }

    static void mesh(MineGloveArt.Media media, int sequence, float time, PoseStack poses,
                     MultiBufferSource buffers, int light) {
        var art = media.mine();
        var positions = new float[art.mesh().positions().length];
        var normals = new float[positions.length];
        Rac1AnimationEvaluator.pose(art.mesh(), Rac1AnimationEvaluator.evaluate(art.skeleton(),
                art.animations()[sequence], time, 1), positions, normals);
        var textures = MINE.get(media, Rac1ImportedItemDrawing.epoch(), art.textures()).toArray(ResourceLocation[]::new);
        Rac1MeshRenderer.render(poses, buffers, art.mesh(), positions, normals, textures, light, false);
    }

    static void invalidate() { MINE.clear(); }
}
