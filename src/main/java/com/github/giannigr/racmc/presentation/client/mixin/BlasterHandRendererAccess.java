package com.github.giannigr.racmc.presentation.client.mixin;

import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ItemInHandRenderer.class)
public interface BlasterHandRendererAccess {
    @Accessor("mainHandItem") ItemStack racmc$renderedMainHand();
    @Accessor("offHandItem") ItemStack racmc$renderedOffHand();
    @Accessor("oMainHandHeight") float racmc$previousMainHandHeight();
    @Accessor("mainHandHeight") float racmc$mainHandHeight();
}
