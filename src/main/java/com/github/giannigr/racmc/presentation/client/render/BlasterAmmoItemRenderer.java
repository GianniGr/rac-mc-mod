package com.github.giannigr.racmc.presentation.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** The original textured world pickup, fitted to Minecraft item contexts. */
public final class BlasterAmmoItemRenderer extends BlockEntityWithoutLevelRenderer {
    public BlasterAmmoItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose,
                             MultiBufferSource buffers, int light, int overlay) {
        Rac1AmmoDrawing.BLASTER.drawItem(pose, buffers,
                context == ItemDisplayContext.GUI ? Rac1MeshRenderer.FULL_LIGHT : light);
    }
}
