package com.github.giannigr.racmc.presentation.client.gold.mixin;

import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldWeaponDrawing;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ItemInHandRenderer.class)
abstract class GoldWeaponHeldRenderMixin {
    @WrapMethod(method = "renderItem")
    private void racmc$weaponDisplay(LivingEntity holder, ItemStack stack, ItemDisplayContext display,
                                     boolean left, PoseStack poses, MultiBufferSource buffers,
                                     int light, Operation<Void> draw) {
        Rac1GoldWeaponDrawing.withHeld(holder, stack, display, left,
                () -> draw.call(holder, stack, display, left, poses, buffers, light));
    }
}
