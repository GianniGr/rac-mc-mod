package com.github.giannigr.racmc.gameplay.shop;

import com.github.giannigr.racmc.presentation.client.pda.Rac1PdaScreenCommerce;
import com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy;
import com.github.giannigr.racmc.gameplay.weapons.ryno.RynoItem;
import java.util.List;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import static com.github.giannigr.racmc.gameplay.shop.Rac1ShopPurchases.Status.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Enabled on the orchestrator's wired tree or the pinned P82 integration overlay. */
class RynoCommerceTest {
    @BeforeAll static void bootstrap() {
        assumeTrue("1".equals(System.getenv("RACMC_P82_COMMERCE")), "R.Y.N.O. catalog wiring not requested");
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void kioskQuotesAndCommitsOnlyForLauncherOwners() {
        var inv = new Inventory(null);
        var account = new Account(inv);
        var kiosk = new Rac1ShopPurchases();
        var owner = UUID.randomUUID();
        var vendor = new Rac1ShopSessions.Vendor("minecraft:overworld", BlockPos.asLong(3, 5, 7), UUID.randomUUID());
        var token = kiosk.open(owner, vendor, 20).token();
        var offer = ryno();
        assertTrue(Rac1ShopOffer.registered(false).contains(offer));
        assertFalse(offer.stock().ordinaryCrate());
        assertInstanceOf(RynoItem.class, offer.stock().weapon().orElseThrow());
        assertEquals(1, new ItemStack(offer.stock().weapon().orElseThrow()).getMaxStackSize());
        assertEquals(STALE_OFFER, kiosk.quote(owner, token, vendor, 1, offer, 4, 20, inv, Items.BOW, account).status());
        assertEquals(STALE_QUOTE, kiosk.buy(owner, token, vendor, 2, UUID.randomUUID(), 21, inv, Items.BOW, account).status());
        inv.setItem(Inventory.SLOT_OFFHAND, new ItemStack(offer.stock().weapon().orElseThrow()));
        var stale = kiosk.quote(owner, token, vendor, 3, offer, 4, 22, inv, Items.BOW, account);
        assertEquals(QUOTED, stale.status());
        inv.setItem(Inventory.SLOT_OFFHAND, ItemStack.EMPTY);
        assertEquals(STALE_OFFER, kiosk.buy(owner, token, vendor, 4, stale.quote().id(), 23, inv, Items.BOW, account).status());
        assertEquals(0, offer.stock().count(inv));
        assertEquals(1_000, account.balance());
        inv.setItem(3, new ItemStack(offer.stock().weapon().orElseThrow()));
        var quote = kiosk.quote(owner, token, vendor, 5, offer, 4, 24, inv, Items.BOW, account);
        assertEquals(QUOTED, quote.status());
        assertEquals(Rac1ShopDelivery.Kind.AMMO, quote.quote().kind());
        assertEquals(80, quote.quote().price());
        var purchase = kiosk.buy(owner, token, vendor, 6, quote.quote().id(), 25, inv, Items.BOW, account);
        assertEquals(PURCHASED, purchase.status());
        assertEquals(4, offer.stock().count(inv));
        assertEquals(1, Rac1AmmoPolicy.count(inv, offer.stock().weapon().orElseThrow()));
        assertEquals(4, purchase.quote().deliveredAmmo());
        assertEquals(1_000 - 80, account.balance());
        assertEquals(FULL, stageFull(offer));

        inv.setItem(1, new ItemStack(offer.stock().ammo().orElseThrow(), 46));
        assertEquals(STOCK_CAP, kiosk.quote(owner, token, vendor, 7, offer, 1, 27, inv, Items.BOW, account).status());
        assertEquals(50, offer.stock().count(inv));
    }

    @Test void pdaListingAndForgedOrStaleQuotesUseLivingInventoryOwnership() {
        var inv = new Inventory(null);
        var account = new Account(inv);
        var service = new Rac1PdaPurchases();
        var owner = UUID.randomUUID();
        var token = service.open(owner, 10);
        var ui = new Rac1PdaScreenCommerce(token, inv);
        var offer = ryno();
        assertFalse(ui.row().offers().contains(offer));
        assertEquals(STALE_OFFER, service.quote(owner, token, 1, offer, 1, 11, inv, Items.BOW, account).status());
        assertEquals(STALE_QUOTE, service.buy(owner, token, 2, UUID.randomUUID(), 12, inv, Items.BOW, account).status());

        inv.setItem(Inventory.SLOT_OFFHAND, new ItemStack(offer.stock().weapon().orElseThrow()));
        assertTrue(ui.refresh());
        assertTrue(ui.row().offers().contains(offer));
        var viewport=ui.row().viewport(120);
        assertTrue(viewport.rows().get(viewport.selection()).ammo());
        var first = service.quote(owner, token, 3, offer, 2, 13, inv, Items.BOW, account);
        assertEquals(QUOTED, first.status());
        assertEquals(100, first.quote().price());
        assertEquals(Rac1ShopDelivery.Kind.AMMO, first.quote().kind());
        inv.setItem(Inventory.SLOT_OFFHAND, ItemStack.EMPTY);
        assertTrue(ui.refresh());
        assertFalse(ui.row().offers().contains(offer));
        assertEquals(STALE_OFFER, service.buy(owner, token, 4, first.quote().id(), 14, inv, Items.BOW, account).status());
        assertEquals(1_000, account.balance());
        assertEquals(0, offer.stock().count(inv));

        inv.setItem(1, new ItemStack(offer.stock().weapon().orElseThrow()));
        var second = service.quote(owner, token, 5, offer, 1, 15, inv, Items.BOW, account);
        assertEquals(QUOTED, second.status());
        assertEquals(PURCHASED, service.buy(owner, token, 6, second.quote().id(), 16, inv, Items.BOW, account).status());
        assertEquals(1, offer.stock().count(inv));
        assertEquals(950, account.balance());
    }

    @Test void anotherArsenalOfferStillStagedAsWeaponAndInitialFill() {
        var inv = new Inventory(null);
        var staged = Rac1ShopDelivery.stageSelected(inv, Rac1ShopOffer.TESLA_CLAW, 1, false);
        assertNull(staged.failure());
        assertEquals(Rac1ShopDelivery.Kind.WEAPON, staged.delivery().kind());
        assertEquals(40_000, staged.delivery().price());
        assertEquals(120, staged.delivery().grantedArrows());
        assertEquals(Rac1ShopDelivery.Failure.STALE_OFFER,
                Rac1ShopDelivery.stageSelected(inv, Rac1ShopOffer.TESLA_CLAW, 1, true).failure());
    }

    @Test void pdaRemovesSelectedRynoDuringAnInflightQuoteAndIgnoresTheLateReview() {
        var inv = new Inventory(null);
        var offer = ryno();
        inv.setItem(0, new ItemStack(offer.stock().weapon().orElseThrow()));
        var token = UUID.randomUUID();
        var ui = new Rac1PdaScreenCommerce(token, inv);
        var request = ui.request().intent();
        assertEquals(11, request.offer().wireId());
        inv.setItem(0, ItemStack.EMPTY);
        assertTrue(ui.refresh());
        assertTrue(ui.row().offers().isEmpty());
        var quote = new Rac1ShopPurchases.Quote(UUID.randomUUID(), Rac1ShopDelivery.Kind.AMMO, 1, 50, 0, 1, 100, offer);
        assertTrue(ui.receive(new Rac1PdaNetwork.Reply(token, request.sequence(),
                new Rac1ShopPurchases.Result(QUOTED, quote, false))));
        assertNull(ui.flow().quote());
        assertNull(ui.confirm());
        assertTrue(ui.row().offers().isEmpty());
    }

    @Test void actualRegisteredOwnedInventoryGivesZeroOneTwoAndElevenAmmoOffers() {
        var inventory=new Inventory(null);
        var ui=new Rac1PdaScreenCommerce(UUID.randomUUID(),inventory);
        assertTrue(ui.row().offers().isEmpty());
        var eligible=Rac1ShopOffer.registered(true);
        assertEquals(List.of(0,1,3,4,5,6,7,8,9,10,11),eligible.stream().map(Rac1ShopOffer::wireId).toList());
        for (int i=0;i<eligible.size();i++) {
            inventory.setItem(i,new ItemStack(eligible.get(i).stock().weapon().orElseThrow()));
            assertTrue(ui.refresh());
            assertEquals(eligible.subList(0,i+1),ui.row().offers());
        }
        inventory.setItem(eligible.size(),new ItemStack(Rac1ShopOffer.WALLOPER.stock().weapon().orElseThrow()));
        inventory.setItem(eligible.size()+1,new ItemStack(Rac1ShopOffer.TAUNTER.stock().weapon().orElseThrow()));
        assertFalse(ui.refresh());
        assertEquals(eligible,ui.row().offers());
    }

    private static Rac1ShopPurchases.Status stageFull(Rac1ShopOffer offer) {
        var inv = new Inventory(null);
        for (int i = 0; i < 36; i++) inv.setItem(i, new ItemStack(Items.STONE, 64));
        inv.setItem(Inventory.SLOT_OFFHAND, new ItemStack(offer.stock().weapon().orElseThrow()));
        return Rac1ShopPurchases.Status.valueOf(Rac1ShopDelivery.stageSelected(inv, offer, 1, false).failure().name());
    }

    private static Rac1ShopOffer ryno() {
        var offer = Rac1ShopOffer.fromWire(11);
        assertEquals("RYNO_AMMO", offer.name());
        assertEquals(50, offer.stock().cap());
        return offer;
    }

    private static final class Account implements Rac1ShopPurchases.Account {
        private final Inventory inventory;
        private long balance = 1_000, revision;

        Account(Inventory inventory) { this.inventory = inventory; }
        @Override public long balance() { return balance; }
        @Override public long revision() { return revision; }
        @Override public boolean commit(Rac1ShopDelivery delivery, long expected, long version) {
            if (balance != expected || revision != version || !delivery.unchanged(inventory)) return false;
            Rac1ShopDelivery.install(inventory, delivery.replacements());
            balance -= delivery.price();
            revision++;
            return true;
        }
    }
}
