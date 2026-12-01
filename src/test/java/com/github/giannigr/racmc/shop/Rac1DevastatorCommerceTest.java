package com.github.giannigr.racmc.shop;

import com.github.giannigr.racmc.item.weapon.Rac1AmmoPolicy;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.github.giannigr.racmc.shop.Rac1ShopDelivery.Kind.*;
import static com.github.giannigr.racmc.shop.Rac1ShopOffer.DEVASTATOR;
import static com.github.giannigr.racmc.shop.Rac1ShopPurchases.Status.*;
import static org.junit.jupiter.api.Assertions.*;

class Rac1DevastatorCommerceTest {
    @BeforeAll static void bootstrap() { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }

    private static Rac1ShopDelivery.Staged stage(Inventory inventory,Rac1ShopOffer offer,int quantity,boolean portable) {
        return Rac1ShopDelivery.stageStock(inventory,Items.SPYGLASS,Items.PAPER,offer,
                portable ? AMMO:Rac1ShopDelivery.offer(inventory,Items.SPYGLASS),
                quantity,Rac1AmmoPolicy.count(inventory,Items.PAPER),portable);
    }

    @Test void stableRegistryKeysAndExactWeaponFloorBeforeOwnedRefill() {
        assertEquals("racmc:devastator",DEVASTATOR.stock().weaponId().toString());
        assertEquals("racmc:devastator_ammo",DEVASTATOR.stock().ammoId().toString());
        for (int initial:new int[]{0,9,10,15}) {
            var checkout=new Checkout();
            checkout.balance=10_050;
            checkout.inventory.setItem(40,new ItemStack(Items.PAPER,initial));
            assertEquals(STALE_OFFER,checkout.portableQuote(1,1,1).status());
            var offer=checkout.kioskQuote(1,1);
            assertEquals(QUOTED,offer.status());
            var quote=offer.quote();
            assertEquals(DEVASTATOR,quote.offer());
            assertEquals(WEAPON,quote.kind());
            assertEquals(10_000,quote.price());
            assertEquals(initial,quote.currentAmmo());
            assertEquals(Math.max(0,10-initial),quote.deliveredAmmo());
            assertEquals(PURCHASED,checkout.kioskBuy(2,quote.id()).status());
            assertTrue(checkout.kioskBuy(2,quote.id()).replay());
            assertEquals(Math.max(10,initial),checkout.ammo());
            assertEquals(50,checkout.balance);
            assertTrue(Rac1AmmoPolicy.owns(checkout.inventory,Items.SPYGLASS));
            var refill=checkout.kioskQuote(3,1).quote();
            assertEquals(AMMO,refill.kind());
            assertEquals(50,refill.price());
        }
    }

    @Test void portableOfferRejectsOverCapStaleOwnershipAndExpiredQuoteBeforeExactCommit() {
        var checkout=new Checkout();
        checkout.balance=100;
        checkout.inventory.setItem(40,new ItemStack(Items.SPYGLASS));
        checkout.inventory.setItem(0,new ItemStack(Items.PAPER,19));
        assertEquals(STOCK_CAP,checkout.portableQuote(1,2,1).status());
        var stale=checkout.portableQuote(2,1,2).quote();
        checkout.inventory.setItem(40,ItemStack.EMPTY);
        assertEquals(STALE_OFFER,checkout.portableBuy(3,stale.id(),3).status());
        checkout.inventory.setItem(40,new ItemStack(Items.SPYGLASS));
        var expired=checkout.portableQuote(4,1,4).quote();
        assertEquals(STALE_QUOTE,checkout.portableBuy(5,expired.id(),expired.expires()).status());
        assertEquals(100,checkout.balance);
        assertEquals(19,checkout.ammo());
        var ready=checkout.portableQuote(6,1,expired.expires()+1).quote();
        assertEquals(100,ready.price());
        assertEquals(DEVASTATOR,ready.offer());
        assertEquals(PURCHASED,checkout.portableBuy(7,ready.id(),expired.expires()+2).status());
        assertTrue(checkout.portableBuy(7,ready.id(),expired.expires()+3).replay());
        assertEquals(0,checkout.balance);
        assertEquals(20,checkout.ammo());
        assertEquals(1,checkout.revision);
    }

    private static final class Checkout implements Rac1ShopPurchases.Account,Rac1ShopAtomicCommit.Debit {
        final Inventory inventory=new Inventory(null);
        final Rac1ShopPurchases kiosk=new Rac1ShopPurchases(ShopTestAmmo::stage,Rac1DevastatorCommerceTest::stage);
        final Rac1PdaPurchases pda=new Rac1PdaPurchases(Rac1ShopDelivery::stagePdaAmmo,Rac1DevastatorCommerceTest::stage);
        final Rac1ShopSessions.Vendor vendor=new Rac1ShopSessions.Vendor("minecraft:overworld",1,UUID.randomUUID());
        final UUID player=UUID.randomUUID(), kioskToken=kiosk.open(player,vendor,0).token(), pdaToken=pda.open(player,0);
        long balance,revision;

        public long balance() { return balance; }
        public long revision() { return revision; }
        public boolean commit(Rac1ShopDelivery delivery,long expectedBalance,long expectedRevision) {
            return Rac1ShopAtomicCommit.run(inventory,delivery,expectedBalance,expectedRevision,this).committed();
        }
        public boolean tryDebit(long amount) {
            if (balance<amount) return false;
            balance-=amount;
            revision++;
            return true;
        }
        int ammo() { return Rac1AmmoPolicy.count(inventory,Items.PAPER); }
        Rac1ShopPurchases.Result kioskQuote(long sequence,int quantity) {
            return kiosk.quote(player,kioskToken,vendor,sequence,DEVASTATOR,quantity,sequence,inventory,Items.BOW,this);
        }
        Rac1ShopPurchases.Result kioskBuy(long sequence,UUID quote) {
            return kiosk.buy(player,kioskToken,vendor,sequence,quote,sequence,inventory,Items.BOW,this);
        }
        Rac1ShopPurchases.Result portableQuote(long sequence,int quantity,long tick) {
            return pda.quote(player,pdaToken,sequence,DEVASTATOR,quantity,tick,inventory,Items.BOW,this);
        }
        Rac1ShopPurchases.Result portableBuy(long sequence,UUID quote,long tick) {
            return pda.buy(player,pdaToken,sequence,quote,tick,inventory,Items.BOW,this);
        }
    }
}
