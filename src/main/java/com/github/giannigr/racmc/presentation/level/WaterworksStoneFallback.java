package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStoneEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;

/** Covers the actual support plane while the verified local scenery is being prepared. */
final class WaterworksStoneFallback extends EntityRenderer<WaterworksStoneEntity> {
    private final BlockRenderDispatcher blocks;

    WaterworksStoneFallback(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher();
    }

    @Override
    public void render(WaterworksStoneEntity stone, float yaw, float tickDelta, PoseStack pose,
                       MultiBufferSource buffers, int light) {
        if (stone.placement() < 0 || !NovalisPlatformClient.drawsFallback(stone, stone.placement())) return;
        var cap = stone.getBoundingBox();
        var relative = cap.move(stone.getPosition(tickDelta).reverse());
        pose.pushPose();
        pose.translate(relative.minX, relative.minY, relative.minZ);
        pose.scale((float) cap.getXsize(), (float) cap.getYsize(), (float) cap.getZsize());
        blocks.renderSingleBlock(Blocks.STONE.defaultBlockState(), pose, buffers, light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }

    @Override
    public ResourceLocation getTextureLocation(WaterworksStoneEntity stone) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
