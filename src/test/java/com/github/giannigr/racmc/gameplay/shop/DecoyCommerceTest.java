package com.github.giannigr.racmc.gameplay.shop;

import java.util.Arrays;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class DecoyCommerceTest {
    @Test void creativeKeysAndOwnedPdaUseTheOriginalStock() {
        var binding = Arrays.stream(Rac1ShopOffer.values()).filter(offer -> offer.name().equals("DECOY_GLOVE")).findFirst();
        assumeTrue(binding.isPresent(), "T44 shared Decoy Glove wiring not installed");
        var offer = binding.orElseThrow();
        var stock = offer.stock();
        assertEquals(8, offer.wireId());
        assertSame(offer, Rac1ShopOffer.fromWire(8));
        assertEquals("Decoy Glove", offer.label());
        assertEquals("racmc:decoy_glove", stock.weaponId().toString());
        assertEquals("racmc:decoy_glove_ammo", stock.ammoId().toString());
        assertEquals(1, stock.weapon().orElseThrow().getDefaultMaxStackSize());
        assertEquals(20, stock.cap());
        assertTrue(stock.ordinaryCrate());
        assertEquals(2, stock.pickupUnits());

        var inventory = new Inventory(null);
        assertEquals(Rac1ShopDelivery.Failure.STALE_OFFER,
                Rac1ShopDelivery.stageSelected(inventory, offer, 1, true).failure());
        var starter = Rac1ShopDelivery.stageSelected(inventory, offer, 1, false).delivery();
        assertNotNull(starter);
        assertEquals(7500, starter.price());
        assertEquals(10, starter.grantedArrows());
        Rac1ShopDelivery.install(inventory, starter.replacements());

        var pda = Rac1ShopDelivery.stageSelected(inventory, offer, 2, true).delivery();
        assertEquals(100, pda.price());
        assertEquals(2, pda.grantedArrows());
        var kiosk = Rac1ShopDelivery.stageSelected(inventory, offer, 10, false).delivery();
        assertEquals(100, kiosk.price());
        Rac1ShopDelivery.install(inventory, kiosk.replacements());
        assertEquals(Rac1ShopDelivery.Failure.STOCK_CAP,
                Rac1ShopDelivery.stageSelected(inventory, offer, 1, true).failure());
        inventory.setItem(0, ItemStack.EMPTY);
        assertEquals(Rac1ShopDelivery.Failure.STALE_OFFER,
                Rac1ShopDelivery.stageSelected(inventory, offer, 1, true).failure());
    }
}
