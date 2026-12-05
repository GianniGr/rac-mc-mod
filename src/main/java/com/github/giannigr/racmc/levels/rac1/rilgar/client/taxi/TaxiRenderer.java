package com.github.giannigr.racmc.levels.rac1.rilgar.client.taxi;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import com.github.giannigr.racmc.levels.rac1.rilgar.taxi.RilgarTaxiEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@SuppressWarnings("removal")
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class TaxiRenderer extends EntityRenderer<RilgarTaxiEntity> {
    private final BlockRenderDispatcher blocks;

    private TaxiRenderer(EntityRendererProvider.Context context) {
        super(context);
        blocks = context.getBlockRenderDispatcher();
    }

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(RilgarTaxiEntity.registeredType(), TaxiRenderer::new);
    }

    @Override public ResourceLocation getTextureLocation(RilgarTaxiEntity taxi) { return TextureAtlas.LOCATION_BLOCKS; }

    @Override
    public void render(RilgarTaxiEntity taxi, float yaw, float partialTick, PoseStack poses,
                       MultiBufferSource buffers, int light) {
        if (taxi.isInvisible()) return;
        var ready = TaxiMedia.get();
        poses.pushPose();
        try {
            // Retail local +X is forward. Visual hover motion is independent of the seat and hull.
            poses.mulPose(Axis.YP.rotationDegrees(-90 - yaw));
            if (taxi.travelling()) {
                float phase = (taxi.tickCount + partialTick) * .17F;
                poses.translate(0, .08F * Mth.sin(phase), 0);
                poses.mulPose(Axis.XP.rotationDegrees(2 * Mth.cos(phase)));
                poses.mulPose(Axis.ZP.rotationDegrees(2 * Mth.sin(phase)));
            }
            if (ready == null) {
                fallback(poses, buffers, light);
            } else {
                var model = ready.model();
                float scale = (float) RilgarCourseTransform.BLOCKS_PER_SOURCE_UNIT;
                poses.scale(scale, scale, scale);
                Rac1MeshRenderer.render(poses, buffers, model.asset().mesh(), model.positions(), model.normals(),
                        ready.textures(), light, false);
            }
        } finally {
            poses.popPose();
        }
        super.render(taxi, yaw, partialTick, poses, buffers, light);
    }

    private void fallback(PoseStack pose, MultiBufferSource buffers, int light) {
        piece(Blocks.YELLOW_TERRACOTTA, pose, buffers, light, -1.75, -.61, -.70, 2.67F, 1.19F, 1.40F);
        piece(Blocks.YELLOW_TERRACOTTA, pose, buffers, light, .92, -.52, -.65, .75F, .78F, 1.30F);
        piece(Blocks.IRON_BLOCK, pose, buffers, light, -2.61, -.28, -.41, .86F, .69F, .82F);
        piece(Blocks.LIGHT_BLUE_STAINED_GLASS, pose, buffers, light, .44, .57, -.52, .45F, .17F, 1.04F);
        for (double side : new double[]{-.83, .38}) {
            piece(Blocks.POLISHED_BLACKSTONE, pose, buffers, light, -.64, -1.16, side, 1.55F, .84F, .45F);
        }
    }

    private void piece(Block block, PoseStack pose, MultiBufferSource buffers, int light,
                       double x, double y, double z, float width, float height, float depth) {
        pose.pushPose();
        pose.translate(x, y, z);
        pose.scale(width, height, depth);
        blocks.renderSingleBlock(block.defaultBlockState(), pose, buffers, light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
    }
}
