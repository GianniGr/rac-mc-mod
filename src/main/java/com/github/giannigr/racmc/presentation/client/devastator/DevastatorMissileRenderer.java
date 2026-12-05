package com.github.giannigr.racmc.presentation.client.devastator;

import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.gameplay.weapons.devastator.Rac1DevastatorMissile;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** Class 153 rigid source geometry follows the native interpolated projectile origin. */
final class DevastatorMissileRenderer extends EntityRenderer<Rac1DevastatorMissile> {
    static final float SPAWN_SCALE = 2;
    private static final Rac1ItemTextureLease<ResourceLocation> TEXTURES =
            Rac1ImportedItemDrawing.textures("devastator_missile");

    DevastatorMissileRenderer(EntityRendererProvider.Context context) { super(context); }

    static void clearTextures() { TEXTURES.clear(); }

    @Override public boolean shouldRender(Rac1DevastatorMissile missile, Frustum frustum, double x, double y, double z) {
        // The corrected muzzle can be visible even when the small native collider is out of frame.
        return DevastatorClient.nearLaunch(missile, x, y, z) || super.shouldRender(missile, frustum, x, y, z);
    }

    @Override public void render(Rac1DevastatorMissile missile, float yaw, float partial, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        var source = DevastatorClient.media();
        if (source == null || source.models() == null || !DevastatorClient.visibleFlight(missile)) return;
        if (DevastatorClient.deferLaunch(missile, partial, light)) return;
        draw(source, pose, buffers, light, missile.getDeltaMovement().normalize(), 1, false);
    }

    static void draw(DevastatorMedia source, PoseStack pose, MultiBufferSource buffers, int light, Vec3 heading,
                     float scale, boolean flush) {
        if (heading.lengthSqr() == 0) return;
        var actor = source.models().missile();
        var locations = TEXTURES.get(actor, Rac1ImportedItemDrawing.epoch(), actor.textures())
                .toArray(ResourceLocation[]::new);
        pose.pushPose();
        try {
            pose.mulPose(orientation(heading));
            float size = SPAWN_SCALE * scale;
            pose.scale(size, size, size);
            Rac1MeshRenderer.render(pose, buffers, actor.mesh(), locations, light, flush);
        } finally {
            pose.popPose();
        }
    }

    static Quaternionf orientation(Vec3 unit) {
        return new Quaternionf().rotationTo(1, 0, 0, (float) unit.x, (float) unit.y, (float) unit.z);
    }

    @Override public ResourceLocation getTextureLocation(Rac1DevastatorMissile missile) {
        // Required EntityRenderer accessor. render() submits the class-153 textures directly.
        return MissingTextureAtlasSprite.getLocation();
    }
}
