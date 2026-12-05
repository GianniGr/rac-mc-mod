package com.github.giannigr.racmc.gameplay.shop;

import com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy;
import java.util.Arrays;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class DoomCommerceTest {
    @BeforeAll static void bootstrap() { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }

    @Test void stockOffersFirstFillAtGadgetronAndOnlyOwnedRefillsInPda() {
        var installed = Arrays.stream(Rac1ShopOffer.values()).filter(o -> o.name().equals("GLOVE_OF_DOOM")).findFirst();
        assumeTrue(installed.isPresent(), "Glove of Doom catalog is added during consolidation");
        var offer = installed.orElseThrow();
        var inventory = new Inventory(null);
        assertEquals(offer, Rac1ShopOffer.fromWire(7));
        assertEquals(Rac1ShopDelivery.Failure.STALE_OFFER, stage(inventory, offer, true, false, 1).failure());
        var initial = stage(inventory, offer, false, true, 1).delivery();
        assertEquals(7_500, initial.price());
        assertEquals(3, initial.grantedArrows());
        inventory.setItem(0, new ItemStack(Items.BOW));
        inventory.setItem(Inventory.SLOT_OFFHAND, new ItemStack(Items.PAPER, 9));
        assertEquals(40, stage(inventory, offer, false, false, 1).delivery().price());
        assertEquals(100, stage(inventory, offer, true, false, 1).delivery().price());
        assertEquals(Rac1ShopDelivery.Failure.STOCK_CAP, stage(inventory, offer, true, false, 2).failure());
    }

    private static Rac1ShopDelivery.Staged stage(Inventory inventory, Rac1ShopOffer offer,
                                                boolean portable, boolean weapon, int quantity) {
        return Rac1ShopDelivery.stageStock(inventory, Items.BOW, Items.PAPER, offer,
                weapon ? Rac1ShopDelivery.Kind.WEAPON : Rac1ShopDelivery.Kind.AMMO, quantity,
                Rac1AmmoPolicy.count(inventory, Items.PAPER), portable);
    }
}
