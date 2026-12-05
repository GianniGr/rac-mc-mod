package com.github.giannigr.racmc.gameplay.weapons.pyrocitor;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.weapons.FireService;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Inventory ammo is distinct from the original give, carry and pickup quantities. */
public final class PyrocitorAmmo {
    public static final int INITIAL = 120;
    public static final int CAPACITY = 240;
    public static final int PICKUP = 20;
    public static final ResourceLocation ITEM_ID =
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "pyrocitor_ammo");

    private static final FireService.AmmoReservation PREPAID = new FireService.AmmoReservation() {
        @Override public void commit() {}
        @Override public void refund() {}
    };

    private PyrocitorAmmo() {}

    public static boolean matches(ItemStack stack) {
        return !stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(ITEM_ID);
    }

    public static int count(Player player) {
        int count = matches(player.getOffhandItem()) ? player.getOffhandItem().getCount() : 0;
        for (var stack : player.getInventory().items) if (matches(stack)) count += stack.getCount();
        return count;
    }

    static FireService.AmmoReservation reserve(Player player, boolean charge) {
        if (!charge || player.getAbilities().instabuild) return PREPAID;
        var inventory = player.getInventory();
        int slot = Inventory.SLOT_OFFHAND;
        if (!matches(player.getOffhandItem())) {
            for (slot = 0; slot < inventory.items.size(); slot++) {
                if (matches(inventory.items.get(slot))) break;
            }
            if (slot == inventory.items.size()) return null;
        }
        int source = slot;
        ItemStack payment = inventory.getItem(source).split(1);
        inventory.setChanged();
        return new FireService.AmmoReservation() {
            @Override public void commit() {}

            @Override public void refund() {
                var current = inventory.getItem(source);
                if (current.isEmpty()) inventory.setItem(source, payment);
                else if (ItemStack.isSameItemSameComponents(current, payment)
                        && current.getCount() < current.getMaxStackSize()) current.grow(1);
                else inventory.placeItemBackInInventory(payment);
                inventory.setChanged();
            }
        };
    }
}
