package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.gameplay.movers.platform.NovalisPlatformEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;

/** Cap at the actual native support plane while local Novalis media cannot be drawn. */
final class NovalisPlatformFallback extends EntityRenderer<NovalisPlatformEntity> {
    private final BlockRenderDispatcher blocks;

    NovalisPlatformFallback(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher();
    }

    @Override
    public void render(NovalisPlatformEntity platform, float yaw, float tickDelta, PoseStack pose,
                       MultiBufferSource buffers, int light) {
        var route = platform.route();
        if (route == null || !NovalisPlatformClient.drawsFallback(platform, route.placement())) return;
        float width = (float) (route.halfWidth() * 2);
        pose.pushPose();
        pose.translate(-route.halfWidth(), -route.depth(), -route.halfWidth());
        pose.scale(width, (float) route.depth(), width);
        blocks.renderSingleBlock(Blocks.IRON_BLOCK.defaultBlockState(), pose, buffers, light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }

    @Override
    public ResourceLocation getTextureLocation(NovalisPlatformEntity platform) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
