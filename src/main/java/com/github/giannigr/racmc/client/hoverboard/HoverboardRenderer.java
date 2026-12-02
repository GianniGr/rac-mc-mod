package com.github.giannigr.racmc.client.hoverboard;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.hoverboard.Hoverboards;
import com.github.giannigr.racmc.hoverboard.Rac1Hoverboard;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class HoverboardRenderer extends EntityRenderer<Rac1Hoverboard> {
    private HoverboardRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0.36F;
    }

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(Hoverboards.TYPE.get(), HoverboardRenderer::new);
    }

    @Override public void render(Rac1Hoverboard board, float yaw, float partialTick, PoseStack poses,
                                 MultiBufferSource buffers, int light) {
        drawBoard(poses, buffers, light, yaw, board.visualBank(partialTick), board.visualAirTicks(), partialTick,
                board.isRampJump());
        super.render(board, yaw, partialTick, poses, buffers, light);
    }

    /** Render from feet origin. Also usable by a native rival display with no player-board authority. */
    public static void drawBoard(PoseStack poses, MultiBufferSource buffers, int light, float yaw,
                                 float bank, int airTicks, float partialTick) {
        drawBoard(poses, buffers, light, yaw, bank, airTicks, partialTick, false);
    }

    private static void drawBoard(PoseStack poses, MultiBufferSource buffers, int light, float yaw,
                                  float bank, int airTicks, float partialTick, boolean ramp) {
        poses.pushPose();
        try {
            poses.mulPose(Axis.YP.rotationDegrees(-yaw));
            poses.translate(0, Rac1Hoverboard.DECK_HEIGHT, 0);
            poses.mulPose(Axis.ZP.rotationDegrees(bank));
            drawDeck(poses, buffers, light, airTicks, partialTick, ramp);
        } finally {
            poses.popPose();
        }
    }

    static void drawDeck(PoseStack poses, MultiBufferSource buffers, int light,
                         int airTicks, float partialTick, boolean ramp) {
        HoverboardResources.request();
        var art = HoverboardResources.get();
        if (art != null && art.textures().length != 0 && art.neutral() != null) {
            poses.mulPose(Axis.YP.rotationDegrees(-90)); // Retail local +X points along Minecraft local +Z.
            poses.scale(0.75F, 0.75F, 0.75F);
            var frames = ramp ? art.ramp() : art.jump();
            var sample = airTicks > 0
                    ? frames[Math.min(frames.length - 1, (int) ((airTicks - 1 + partialTick) * 1.5F))]
                    : art.neutral();
            Rac1MeshRenderer.render(poses, buffers, art.media().art().mesh(), sample.positions(),
                    sample.normals(), art.textures(), light, false);
        } else {
            box(poses, buffers, light, Blocks.GRAY_CONCRETE, -.22, -.10, -.35, .44F, .10F, .69F);
            box(poses, buffers, light, Blocks.CYAN_CONCRETE, -.16, -.08, .34, .32F, .08F, .08F);
            box(poses, buffers, light, Blocks.ORANGE_CONCRETE, -.15, -.11, -.41, .30F, .055F, .08F);
        }
    }

    private static void box(PoseStack poses, MultiBufferSource buffers, int light, Block block,
                            double x, double y, double z, float width, float height, float length) {
        poses.pushPose();
        poses.translate(x, y, z);
        poses.scale(width, height, length);
        Minecraft.getInstance().getBlockRenderer().renderSingleBlock(block.defaultBlockState(), poses,
                buffers, light, OverlayTexture.NO_OVERLAY);
        poses.popPose();
    }

    @Override public ResourceLocation getTextureLocation(Rac1Hoverboard board) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
