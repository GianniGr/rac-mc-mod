package com.github.giannigr.racmc.gold.weapon;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/** Resolve the variant of a base stack in the context of its holder. */
public final class Rac1GoldWeaponVariants {
    private Rac1GoldWeaponVariants() {}

    /** Capture once when an authoritative action is admitted. */
    public static boolean isGoldForUse(ServerPlayer player, Rac1GoldWeapon family, ItemStack stack) {
        // The purchase producer supplies the authoritative ownership query at integration.
        return false;
    }

    /** Resolve an actor's displayed stack. An unowned context (e.g. dropped art) is normal. */
    public static boolean isGoldForDisplay(LivingEntity holder, ItemStack stack) {
        if (holder == null || stack.isEmpty()) return false;
        return Rac1GoldWeapon.byBaseItemId(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString())
                .filter(family -> holder instanceof ServerPlayer player && isGoldForUse(player, family, stack))
                .isPresent();
    }
}
