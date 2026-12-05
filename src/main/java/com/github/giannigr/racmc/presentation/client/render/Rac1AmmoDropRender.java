package com.github.giannigr.racmc.presentation.client.render;

import com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

/** Copy count for the native dropped-item model, also used by the native take animation. */
public final class Rac1AmmoDropRender {
    private static final Rac1AmmoPolicy[] AMMO = Rac1AmmoPolicy.values();
    private static final ThreadLocal<ItemStack> DROPPED_AMMO = new ThreadLocal<>();

    private Rac1AmmoDropRender() {}

    public static void drawDroppedStack(ItemStack stack, Runnable draw) {
        if (stack.getCount() <= 1 || !isCatalogAmmo(stack)) {
            draw.run();
            return;
        }
        // The native copy renderer is also called by vaults and ominous item spawners.
        ItemStack previous = DROPPED_AMMO.get();
        DROPPED_AMMO.set(stack);
        try {
            draw.run();
        } finally {
            if (previous == null) DROPPED_AMMO.remove();
            else DROPPED_AMMO.set(previous);
        }
    }

    public static int modelCopies(ItemStack stack, int vanillaCopies) {
        if (DROPPED_AMMO.get() != stack) return vanillaCopies;
        // Consume before any model code can invoke the shared renderer recursively.
        DROPPED_AMMO.remove();
        return 1;
    }

    private static boolean isCatalogAmmo(ItemStack stack) {
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        for (var stock : AMMO) {
            if (id.equals(stock.ammoId())) return true;
        }
        return false;
    }
}
