package com.github.giannigr.racmc.gameplay.weapons;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveStock;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;

/** Bounded weapon and ammo stock. Shop caps are not limits on firing, pickup or item storage. */
public enum Rac1AmmoPolicy {
    BLASTER("blaster", "blaster_ammo", 25, 200, 1, 10, 2500, 100, true),
    BOMB_GLOVE("bomb_glove", "bomb_glove_ammo", 3, 40, 5, 25, 1000, 10, true),
    DEVASTATOR("devastator", "devastator_ammo", 2, 20, 50, 100, 10_000, 10, true),
    PYROCITOR("pyrocitor", "pyrocitor_ammo", 20, 240, 1, 5, 2500, 120, true),
    TESLA_CLAW("tesla_claw", "tesla_claw_ammo", 20, 240, 1, 10, 40000, 120, true),
    MINE_GLOVE(MineGloveStock.WEAPON, MineGloveStock.AMMO, MineGloveStock.PICKUP, MineGloveStock.CAP,
            MineGloveStock.GADGETRON_REFILL, MineGloveStock.PDA_REFILL, MineGloveStock.PRICE, MineGloveStock.FILL, true),
    GLOVE_OF_DOOM("glove_of_doom", "glove_of_doom_ammo", 1, 10, 40, 100, 7500, 3, true),
    DECOY_GLOVE("decoy_glove", "decoy_glove_ammo", 2, 20, 10, 50, 7500, 10, true),
    DRONE_DEVICE("drone_device", "drone_device_ammo", 1, 10, 40, 100, 7500, 3, true),
    VISIBOMB_GUN("visibomb_gun", "visibomb_ammo", 1, 20, 100, 200, 15000, 10, true),
    RYNO("ryno", "ryno_ammo", 1, 50, 20, 50, 0, 0, false),
    WALLOPER("walloper", 7500),
    TAUNTER("taunter", 2500);

    public static final int MAX_ORDER = 240;
    private final ResourceLocation weaponId;
    @Nullable private final ResourceLocation ammoId;
    private final int pickupUnits, cap, kioskPrice, pdaPrice, weaponPrice, weaponFill;
    private final boolean ordinaryCrate;

    Rac1AmmoPolicy(String weaponId, int weaponPrice) {
        this(weaponId, null, 0, 0, 0, 0, weaponPrice, 0, false);
    }

    Rac1AmmoPolicy(String weaponId, @Nullable String ammoId, int pickupUnits, int cap, int kioskPrice, int pdaPrice,
                   int weaponPrice, int weaponFill, boolean ordinaryCrate) {
        this.weaponId = key(weaponId);
        this.ammoId = ammoId == null ? null : key(ammoId);
        this.pickupUnits = pickupUnits;
        this.cap = cap;
        this.kioskPrice = kioskPrice;
        this.pdaPrice = pdaPrice;
        this.weaponPrice = weaponPrice;
        this.weaponFill = weaponFill;
        this.ordinaryCrate = ordinaryCrate;
    }

    public ResourceLocation weaponId() { return weaponId; }
    @Nullable public ResourceLocation ammoId() { return ammoId; }
    public boolean hasAmmo() { return ammoId != null; }
    public Optional<Item> weapon() { return BuiltInRegistries.ITEM.getOptional(weaponId); }
    public Optional<Item> ammo() { return hasAmmo() ? BuiltInRegistries.ITEM.getOptional(ammoId) : Optional.empty(); }
    public int pickupUnits() { return pickupUnits; }
    public int cap() { return cap; }
    public int unitPrice(boolean portable) { return portable ? pdaPrice : kioskPrice; }
    public int weaponPrice() { return weaponPrice; }
    public int weaponFill() { return weaponFill; }
    public boolean ordinaryCrate() { return ordinaryCrate; }
    public boolean owns(Inventory inventory) { return weapon().filter(item -> owns(inventory, item)).isPresent(); }
    public int count(Inventory inventory) { return ammo().map(item -> count(inventory, item)).orElse(0); }

    public static boolean owns(Inventory inventory, Item weapon) {
        return inventory.items.stream().anyMatch(stack -> stack.is(weapon)) || inventory.offhand.getFirst().is(weapon);
    }

    public static int count(Inventory inventory, Item ammo) {
        var offhand = inventory.offhand.getFirst();
        int count = offhand.is(ammo) ? offhand.getCount() : 0;
        for (var stack : inventory.items) if (stack.is(ammo)) count += stack.getCount();
        return count;
    }

    private static ResourceLocation key(String path) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, path);
    }
}
