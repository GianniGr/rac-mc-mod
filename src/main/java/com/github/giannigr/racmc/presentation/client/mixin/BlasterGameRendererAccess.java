package com.github.giannigr.racmc.presentation.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(GameRenderer.class)
public interface BlasterGameRendererAccess {
    @Accessor("renderHand") boolean racmc$rendersHand();
    @Accessor("itemInHandRenderer") ItemInHandRenderer racmc$handRenderer();
    @Invoker("getFov") double racmc$handFov(Camera camera, float partialTick, boolean useSetting);
    @Invoker("bobHurt") void racmc$bobHurt(PoseStack pose, float partialTick);
    @Invoker("bobView") void racmc$bobView(PoseStack pose, float partialTick);
}
