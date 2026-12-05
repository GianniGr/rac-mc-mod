package com.github.giannigr.racmc.gameplay.weapons.devastator;

import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.weapons.FireService.AmmoReservation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

final class DevastatorAmmo {
    private static final AmmoReservation FREE = new AmmoReservation() {
        @Override public void commit() {}
        @Override public void refund() {}
    };

    private DevastatorAmmo() {}

    static int paymentSlot(Inventory inventory) {
        var ammo = RacMcItems.DEVASTATOR_AMMO.get();
        if (inventory.getItem(Inventory.SLOT_OFFHAND).is(ammo)) return Inventory.SLOT_OFFHAND;
        for (int slot = 0; slot < inventory.items.size(); slot++) {
            if (inventory.getItem(slot).is(ammo)) return slot;
        }
        return -1;
    }

    static @Nullable AmmoReservation reserve(Inventory inventory, boolean creative) {
        if (creative) return FREE;
        int source = paymentSlot(inventory);
        if (source < 0) return null;
        var payment = inventory.getItem(source).split(1);
        inventory.setChanged();
        return new AmmoReservation() {
            private boolean resolved;

            @Override public void commit() { resolved = true; }

            @Override public void refund() {
                if (resolved) return;
                resolved = true;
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
