package com.github.giannigr.racmc.presentation.client.visibomb;

import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombMissile;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** Original missile class 172 and its rear class-179 pilot. */
public final class VisibombMissileRenderer extends EntityRenderer<VisibombMissile> {
    private static final Rac1ItemTextureLease<ResourceLocation> MISSILE =
            Rac1ImportedItemDrawing.textures("visibomb_missile");
    private static final Rac1ItemTextureLease<ResourceLocation> GLOW =
            Rac1ImportedItemDrawing.textures("visibomb_missile_glow");

    public VisibombMissileRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override public ResourceLocation getTextureLocation(VisibombMissile missile) {
        return TextureAtlas.LOCATION_BLOCKS;
    }

    @Override public void render(VisibombMissile missile, float yaw, float partial, PoseStack poses,
                                 MultiBufferSource buffers, int light) {
        if (!missile.committed()) return;
        var media = VisibombResources.get();
        if (media == null) return;
        long epoch = Rac1ImportedItemDrawing.epoch();
        var art = media.missile();
        var hitArt = art.mesh();
        var textures = MISSILE.get(media, epoch, art.textures()).toArray(ResourceLocation[]::new);
        var origin = VisibombLaunchJoin.offset(missile, partial);
        poses.pushPose();
        try {
            poses.translate(origin.x, origin.y, origin.z);
            poses.mulPose(Axis.YP.rotationDegrees(-yaw - 90));
            poses.mulPose(Axis.ZP.rotationDegrees(-Mth.lerp(partial, missile.xRotO, missile.getXRot())));
            // +X is source travel; the back face is about +.09 from the authored pivot.
            poses.translate(-.09, 0, 0);
            Rac1MeshRenderer.render(poses, buffers, hitArt, hitArt.positions(), hitArt.normals(), textures, light, false);

            var glow = media.glow();
            var glowTextures = GLOW.get(media, epoch, glow.textures()).toArray(ResourceLocation[]::new);
            poses.translate(.09, 0, 0);
            poses.mulPose(Axis.YP.rotationDegrees(-90));
            float scale = Math.min(.45F, Math.max(.05F, (missile.tickCount + partial) * .15F));
            poses.scale(scale, scale, scale);
            Rac1MeshRenderer.render(poses, buffers, glow.mesh(), glowTextures, Rac1MeshRenderer.FULL_LIGHT, false);
        } finally {
            poses.popPose();
        }
    }
}
