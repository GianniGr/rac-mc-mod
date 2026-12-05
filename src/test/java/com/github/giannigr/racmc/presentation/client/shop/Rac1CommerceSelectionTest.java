package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.gameplay.shop.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class Rac1CommerceSelectionTest {
    private static final Rac1ShopOffer BLASTER=Rac1ShopOffer.BLASTER,BOMB=Rac1ShopOffer.BOMB_AMMO;

    @Test void directionalBrowsingHasEndpointsAndCannotSpendOrWrap() {
        var shop=new Rac1CommerceSelection(List.of(BLASTER,BOMB));
        assertFalse(shop.move(-1)); assertTrue(shop.blaster());
        assertTrue(shop.move(1)); assertEquals(Rac1ShopOffer.BOMB_AMMO,shop.offer());
        assertFalse(shop.move(1)); assertTrue(shop.move(-1));
        assertEquals(Rac1ShopOffer.BLASTER,shop.offer());
        assertThrows(IllegalArgumentException.class,() -> shop.move(0));
        var flow=new Rac1ShopClientFlow(UUID.randomUUID());
        assertTrue(flow.activationDown(262));
        assertFalse(flow.activationDown(262),"OS repeat is not a new browse edge");
        flow.release(262); assertTrue(flow.activationDown(262));
        assertEquals(Rac1ShopClientFlow.Mode.BROWSE,flow.mode());
    }
    private static Rac1ShopPurchases.Quote quote(Rac1ShopOffer row,int qty,int current,int delivered,long total) {
        return new Rac1ShopPurchases.Quote(UUID.randomUUID(),Rac1ShopDelivery.Kind.AMMO,qty,total,current,delivered,200,row);
    }
    @Test void changedInventoryCannotSelectRemovedStockOrMoveItsReceiptToAnotherOffer() {
        var ryno=Rac1ShopOffer.RYNO_AMMO;
        var shop=new Rac1CommerceSelection(List.of(BLASTER,BOMB,ryno));
        assertTrue(shop.select(ryno));
        shop.purchased(quote(ryno,1,0,1,1));
        assertTrue(shop.purchased());
        assertTrue(shop.replaceRows(List.of(BLASTER,BOMB)));
        assertFalse(shop.select(ryno));
        assertEquals(BLASTER,shop.offer());
        assertFalse(shop.purchased());
    }
    @Test void kioskReviewsExactPaidTopUpOnTheSameBombRow() {
        var shop=new Rac1ShopScreenCommerce(UUID.randomUUID(),true).catalog();
        assertTrue(shop.select(BOMB));
        var q=new Rac1ShopPurchases.Quote(UUID.randomUUID(),Rac1ShopDelivery.Kind.WEAPON,1,1000,7,3,200,BOMB);
        assertEquals("Adds 3 rounds (restocks up to 10).",Rac1CommerceScreenText.terms(BOMB,false,q));
        shop.purchased(q);
        assertEquals(BOMB,shop.offer());
        assertFalse(shop.rows().contains(Rac1ShopOffer.BOMB_STARTER));
        assertTrue(shop.purchased());
        shop.requested();
        assertFalse(shop.purchased());
    }
    @Test void supplementalReviewUsesOnlyTheMatchingQuoteAndLeavesQuantityAndTotalToTheArt() {
        var q=quote(BOMB,7,33,7,175);
        assertEquals("Currently carried: 33 rounds. Ammo cap: 40 rounds.",Rac1CommerceScreenText.terms(BOMB,true,q));
        assertEquals("Ammo cap: 200 rounds.",Rac1CommerceScreenText.terms(BLASTER,true,q));
    }
    @Test void kioskQuantityUsesBombCapAndFiveBoltPriceAndDoesNotMatchBlasterQuote() {
        var quantity=new Rac1ShopQuantity();
        var bomb=quote(Rac1ShopOffer.BOMB_AMMO,1,33,1,5);
        quantity.accept(bomb,25); quantity.adjust(200);
        assertEquals(5,quantity.desired(),"Budget is five rounds, not25");
        assertFalse(quantity.matches(bomb));
        quantity.accept(quote(Rac1ShopOffer.BOMB_AMMO,5,33,5,25),25);
        assertTrue(quantity.matches(quote(Rac1ShopOffer.BOMB_AMMO,5,33,5,25)));
        assertFalse(quantity.matches(quote(Rac1ShopOffer.BLASTER,5,33,5,5)));
        quantity.accept(quote(Rac1ShopOffer.BOMB_AMMO,5,39,1,5),1000);
        assertEquals(1,quantity.desired(),"Inventory drift clamps against40, not200");
    }
}
