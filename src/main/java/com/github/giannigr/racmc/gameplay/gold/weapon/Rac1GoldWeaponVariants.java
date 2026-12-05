package com.github.giannigr.racmc.gameplay.gold.weapon;

import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import org.jetbrains.annotations.Nullable;

/** Resolve the variant of a base stack in the context of its holder. */
public final class Rac1GoldWeaponVariants {
    private static final String CREATIVE_GOLD = "racmc:creative_gold_weapon";

    @FunctionalInterface
    public interface ClientDisplay {
        boolean isGold(Player holder, @Nullable InteractionHand hand, ItemStack stack);
    }

    private static volatile ClientDisplay clientDisplay = (holder, hand, stack) -> false;

    private Rac1GoldWeaponVariants() {}

    public static ItemStack creativeStack(Rac1GoldWeapon family) {
        var item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(family.baseItemId())).orElseThrow();
        var stack = new ItemStack(item);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, data -> data.putBoolean(CREATIVE_GOLD, true));
        stack.set(DataComponents.ITEM_NAME,
                Component.translatable("item.racmc.gold_weapon", stack.getHoverName()).withStyle(ChatFormatting.GOLD));
        stack.set(DataComponents.LORE, new ItemLore(List.of(Component.translatable("item.racmc.gold_weapon.creative"))));
        return stack;
    }

    public static boolean isCreativeGold(ItemStack stack) {
        return hasCreativeMarker(stack) && family(stack) != null;
    }

    public static @Nullable Rac1GoldWeapon family(ItemStack stack) {
        return stack.isEmpty() ? null : Rac1GoldWeapon.byBaseItemId(
                BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()).orElse(null);
    }

    /** Capture once when an authoritative action is admitted. */
    public static boolean isGoldForUse(ServerPlayer player, Rac1GoldWeapon family, ItemStack stack) {
        return (player.getMainHandItem() == stack || player.getOffhandItem() == stack)
                && !stack.isEmpty() && family.baseItemId().equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString())
                && hasAccess(player, family, stack, Rac1BoltLedger.get(player.serverLevel()));
    }

    static boolean hasAccess(ServerPlayer player, Rac1GoldWeapon family, ItemStack stack, Rac1BoltLedger ledger) {
        return (player.isCreative() && hasCreativeMarker(stack)) || ledger.ownsGoldWeapon(player.getUUID(), family);
    }

    private static boolean hasCreativeMarker(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).contains(CREATIVE_GOLD);
    }

    /** Use the holder's private inventory view when there is no hand (e.g. the local hotbar). */
    public static boolean isGoldForDisplay(LivingEntity holder, ItemStack stack) {
        return isGoldForDisplay(holder, null, stack);
    }

    /** Supply the actual hand for held art, especially for a tracked remote player. */
    public static boolean isGoldForDisplay(LivingEntity holder, @Nullable InteractionHand hand, ItemStack stack) {
        return holder instanceof Player player && player.level().isClientSide() && !stack.isEmpty()
                && clientDisplay.isGold(player, hand, stack);
    }

    /** Installed by the client-only setup subscriber; no client types are linked here. */
    public static void installClientDisplay(ClientDisplay display) {
        clientDisplay = display;
    }
}
