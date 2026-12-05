package com.github.giannigr.racmc.presentation.client.render;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.content.block.Rac1VendorBlockEntity;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.phys.AABB;

public final class Rac1VendorRenderer implements BlockEntityRenderer<Rac1VendorBlockEntity> {
    /** Source unfold/fold dips below the closed-fit floor; culling only, never model placement/scale. */
    public static final float MIN_ANIMATED_Y=-.5f;
    // Circumscribe the prior ±2.5 block envelope so diagonal viewer-local turns cannot cull its corners.
    private static final double HORIZONTAL_CULL_RADIUS=Math.hypot(2.5,2.5);
    private Object failedSource;

    public Rac1VendorRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public AABB getRenderBoundingBox(Rac1VendorBlockEntity entity) {
        var pos = entity.getBlockPos();
        double x=pos.getX()+.5,z=pos.getZ()+.5;
        return new AABB(x-HORIZONTAL_CULL_RADIUS,pos.getY()+MIN_ANIMATED_Y,z-HORIZONTAL_CULL_RADIUS,
                x+HORIZONTAL_CULL_RADIUS,pos.getY()+6,z+HORIZONTAL_CULL_RADIUS);
    }

    @Override
    public void render(Rac1VendorBlockEntity entity, float partialTick, PoseStack pose,
                        MultiBufferSource buffers, int light, int overlay) {
        if (com.github.giannigr.racmc.presentation.client.shop.Rac1ShopPreviewScreen.suppressesWorld(entity)) return;
        var content = RacMcClient.assets().content().orElse(null);
        if (content == null || content == failedSource || entity.getLevel() == null) {
            return;
        }
        try {
            // Keep precision for the spin even in long-lived worlds.
            double elapsed = (entity.getLevel().getGameTime() + (double) partialTick) / 20.0;
            float seconds = (float) (elapsed % (Math.PI * 2 / 0.6));
            var physical=com.github.giannigr.racmc.presentation.client.shop.Rac1ShopObserverClient.pose(entity,content.vendor(),partialTick);
            if (physical==null) {
                Rac1VendorDrawing.drawInBlock(content,pose,buffers,light,entity.visual().growth(partialTick),seconds);
            } else {
                pose.pushPose();
                try {
                    physical.orient(pose);
                    Rac1VendorDrawing.drawInBlock(content,pose,buffers,light,0,seconds,physical.mesh());
                } finally { pose.popPose(); }
            }
        } catch (RuntimeException exception) {
            failedSource = content;
            RacMcMod.LOGGER.error("The Gadgetron vendor could not be drawn.", exception);
        }
    }
}
