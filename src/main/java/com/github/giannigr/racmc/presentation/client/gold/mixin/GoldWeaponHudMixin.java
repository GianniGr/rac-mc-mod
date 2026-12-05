package com.github.giannigr.racmc.presentation.client.gold.mixin;

import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldWeaponHud;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
abstract class GoldWeaponHudMixin {
    @Inject(method = "renderSlot", at = @At("TAIL"))
    private void racmc$goldIcon(GuiGraphics graphics, int x, int y, DeltaTracker time, Player player,
                                ItemStack stack, int seed, CallbackInfo callback) {
        Rac1GoldWeaponHud.hotbar(graphics, player, stack, x, y);
    }

    @WrapOperation(method = "renderSelectedItemName(Lnet/minecraft/client/gui/GuiGraphics;I)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/item/ItemStack;getHighlightTip(Lnet/minecraft/network/chat/Component;)Lnet/minecraft/network/chat/Component;"))
    private Component racmc$goldName(ItemStack stack, Component name, Operation<Component> highlight) {
        return highlight.call(stack, Rac1GoldWeaponHud.label(stack, name));
    }
}
