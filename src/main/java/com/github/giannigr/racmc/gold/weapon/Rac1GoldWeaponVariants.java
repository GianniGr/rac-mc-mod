package com.github.giannigr.racmc.gold.weapon;

import com.github.giannigr.racmc.loot.Rac1BoltLedger;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Resolve the variant of a base stack in the context of its holder. */
public final class Rac1GoldWeaponVariants {
    @FunctionalInterface
    public interface ClientDisplay {
        boolean isGold(Player holder, @Nullable InteractionHand hand, ItemStack stack);
    }

    private static volatile ClientDisplay clientDisplay = (holder, hand, stack) -> false;

    private Rac1GoldWeaponVariants() {}

    /** Capture once when an authoritative action is admitted. */
    public static boolean isGoldForUse(ServerPlayer player, Rac1GoldWeapon family, ItemStack stack) {
        return (player.getMainHandItem() == stack || player.getOffhandItem() == stack)
                && matches(family, stack)
                && Rac1BoltLedger.get(player.serverLevel()).ownsGoldWeapon(player.getUUID(), family);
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

    private static boolean matches(Rac1GoldWeapon family, ItemStack stack) {
        return !stack.isEmpty() && family.baseItemId().equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
    }
}
