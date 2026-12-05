package com.github.giannigr.racmc.presentation.client.gold;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponVariants;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class Rac1GoldWeaponHud {
    private Rac1GoldWeaponHud() {}

    public static Component label(ItemStack stack, Component name) {
        return !Rac1GoldWeaponVariants.isCreativeGold(stack) && Rac1GoldWeaponDrawing.isLocalInventoryGold(stack)
                ? Component.translatable("item.racmc.gold_weapon", name).withStyle(ChatFormatting.GOLD) : name;
    }

    @SubscribeEvent
    public static void tooltip(ItemTooltipEvent event) {
        var tooltip = event.getToolTip();
        if (!tooltip.isEmpty() && event.getEntity() == Minecraft.getInstance().player) {
            tooltip.set(0, label(event.getItemStack(), tooltip.getFirst()));
        }
    }

    public static void hotbar(GuiGraphics graphics, Player owner, ItemStack stack, int x, int y) {
        if (!Rac1GoldWeaponClient.isGold(owner, stack)) return;
        var icon = Rac1GoldWeaponDrawing.icon(Rac1GoldWeaponVariants.family(stack));
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(0, 0, 200);
            if (icon == null) {
                graphics.drawString(Minecraft.getInstance().font, "G", x, y, 0xFFFFAA00);
            } else {
                graphics.flush();
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                graphics.blit(icon, x - 1, y - 1, 10, 10, 0, 0, 32, 32, 32, 32);
                RenderSystem.disableBlend();
            }
        } finally {
            graphics.pose().popPose();
        }
    }
}
