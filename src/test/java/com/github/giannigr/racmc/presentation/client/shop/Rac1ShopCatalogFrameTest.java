package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.presentation.client.Rac1BoltHudLayout;
import com.github.giannigr.racmc.gameplay.shop.*;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static com.github.giannigr.racmc.gameplay.shop.Rac1ShopDelivery.Kind.*;
import static com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer.*;
import static com.github.giannigr.racmc.gameplay.shop.Rac1ShopPurchases.Status.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT;
import static org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT;

class Rac1ShopCatalogFrameTest {
    @Test void everyProjectedCellSelectsStockWithoutRequestingAQuote() {
        var offers=List.of(BLASTER,BOMB_AMMO,DEVASTATOR,PYROCITOR,TESLA_CLAW);
        var shop=new Rac1ShopScreenCommerce(UUID.randomUUID(),offers);
        var frame=shop.frame(stock -> stock==TESLA_CLAW,1);
        var strip=new Rac1ShopLayout.Rectangle(88.25,145.75,166,45);
        var viewport=Rac1BoltHudLayout.commerceViewport(717,37,431,448);
        var blit=Rac1ShopLayout.Blit.scene(viewport);
        int y=blit.y()+(int)((strip.y()+25)*blit.height()/448);
        assertNull(frame.stockAt(strip,blit.sourceX(blit.x(),0,512),blit.sourceY(y,0,448)));
        for (int i=offers.size()-1;i>=0;i--) {
            double center=strip.x()+(Rac1ShopCatalogFrame.frameX(i)+28)*frame.cellScale(strip);
            int x=blit.x()+(int)(center*blit.width()/512);
            var stock=frame.stockAt(strip,blit.sourceX(x,0,512),blit.sourceY(y,0,448));
            assertEquals(offers.get(i),stock);
            assertTrue(shop.select(stock));
            assertEquals(stock,shop.catalog().offer());
            assertEquals(Rac1ShopClientFlow.Mode.BROWSE,shop.flow().mode());
            assertNull(shop.flow().quote());
        }
        assertFalse(shop.select(BLASTER));
        var request=shop.request();
        assertEquals(BLASTER,request.offer());
        assertFalse(shop.select(TESLA_CLAW));
    }

    @Test void stableShortListStartsOnBlasterStopsAtBothEndsAndShowsEachSlotsKind() {
        var shop=new Rac1ShopScreenCommerce(UUID.randomUUID(),true);
        var before=shop.frame(key -> key==BOMB_AMMO,0);
        assertEquals(List.of(BLASTER,BOMB_AMMO),before.rows().stream().map(Rac1ShopCatalogFrame.Row::stock).toList());
        assertEquals(List.of(0,2),before.rows().stream().map(Rac1ShopCatalogFrame.Row::iconFrame).toList());
        assertEquals(BLASTER,before.selected().stock());
        assertFalse(shop.move(-1));
        assertTrue(shop.move(1));
        assertFalse(shop.move(1));
        var second=shop.frame(key -> key==BOMB_AMMO,1);
        assertEquals(5,second.selected().price());
        assertEquals(8,before.frameX());
        assertEquals(64,second.frameX());
        assertEquals(0xff808040,Rac1ShopCatalogFrame.frameColor(0));
        assertEquals(0xffb8b85c,Rac1ShopCatalogFrame.frameColor(15));
        assertEquals(0xff808040,Rac1ShopCatalogFrame.frameColor(16));
        assertTrue(shop.move(-1));
        assertEquals(before,shop.frame(key -> key==BOMB_AMMO,2));
        var single=new Rac1ShopScreenCommerce(UUID.randomUUID(),false);
        assertEquals(1,single.frame(key -> false,0).rows().size());
        assertFalse(single.move(1));
    }

    @Test void arsenalBrowseMaintainsPerStockArtKindAndAdmitsQuantityAboveLegacyLimit() {
        var offers=List.of(BLASTER,BOMB_AMMO,DEVASTATOR,PYROCITOR,TESLA_CLAW);
        var shop=new Rac1ShopScreenCommerce(UUID.randomUUID(),offers);
        for (var offer:offers) {
            if (offer!=BLASTER) assertTrue(shop.move(1));
            assertEquals(offer,shop.frame(stock -> stock==TESLA_CLAW,1).selected().stock());
        }
        assertFalse(shop.move(1));
        var frame=shop.frame(stock -> stock==TESLA_CLAW,1);
        assertEquals(List.of(0,0,0,0,2),frame.rows().stream().map(Rac1ShopCatalogFrame.Row::iconFrame).toList());
        var strip=new Rac1ShopLayout.Rectangle(0,0,166,45);
        assertTrue((frame.frameX()+56)*frame.cellScale(strip)<=strip.width()+.001);
        var request=shop.flow().request(240,TESLA_CLAW);
        assertEquals(TESLA_CLAW,request.offer());
        assertEquals(240,request.quantity());
    }

    @Test void thirdCellStaysInTheSameStripAcrossQuoteAndReceipt() {
        var shop=new Rac1ShopScreenCommerce(UUID.randomUUID(),List.of(BLASTER,BOMB_AMMO,DEVASTATOR));
        assertTrue(shop.move(1));
        assertTrue(shop.move(1));
        assertFalse(shop.move(1));
        var before=shop.frame(key -> key==BOMB_AMMO,1);
        assertEquals(List.of(BLASTER,BOMB_AMMO,DEVASTATOR),before.rows().stream().map(Rac1ShopCatalogFrame.Row::stock).toList());
        assertEquals(List.of(0,2,0),before.rows().stream().map(Rac1ShopCatalogFrame.Row::iconFrame).toList());
        assertEquals(120,before.frameX());
        assertEquals(10_000,before.selected().price());
        var strip=new Rac1ShopLayout.Rectangle(0,0,158,58);
        assertEquals(158,(before.frameX()+56)*before.cellScale(strip),1e-8);

        var weapon=quote(DEVASTATOR,WEAPON);
        var buy=confirm(shop,weapon);
        assertFalse(shop.move(-1));
        assertEquals(before,shop.frame(key -> key!=BLASTER,2),"The reviewed offer remains the weapon until receipt");
        var cues=new AtomicInteger();
        assertTrue(receive(shop,buy,PURCHASED,weapon,false,3,cues::incrementAndGet));
        assertFalse(receive(shop,buy,PURCHASED,weapon,true,4,cues::incrementAndGet));
        assertEquals(1,cues.get());
        var after=shop.frame(key -> key==BOMB_AMMO,5);
        assertEquals(before.rows().subList(0,2),after.rows().subList(0,2));
        assertEquals(before.frameX(),after.frameX());
        assertEquals(DEVASTATOR,after.selected().stock());
        assertEquals(2,after.selected().iconFrame());
        assertEquals(50,after.selected().price());
        var refill=shop.request();
        assertEquals(DEVASTATOR,refill.offer());
        assertFalse(receive(shop,refill,QUOTED,quote(BOMB_AMMO,AMMO),false,6,cues::incrementAndGet));
        assertTrue(receive(shop,refill,QUOTED,quote(DEVASTATOR,AMMO),false,6,cues::incrementAndGet));
        assertTrue(shop.adjust(1));
        assertEquals(DEVASTATOR,shop.requote(7).offer());
    }

    @Test void weaponReceiptBridgesEitherInventorySyncOrderingAndKeepsSelectedStock() {
        for (boolean inventoryFirst:new boolean[]{false,true}) {
            var shop=new Rac1ShopScreenCommerce(UUID.randomUUID(),true);
            var owned=EnumSet.noneOf(Rac1ShopOffer.class);
            assertTrue(shop.move(1));
            var weapon=quote(BOMB_AMMO,WEAPON);
            var buy=confirm(shop,weapon);
            assertFalse(shop.move(-1));
            if (inventoryFirst) owned.add(BOMB_AMMO);
            assertFalse(shop.frame(owned::contains,10).selected().ammo(),"Live reviewed weapon quote is authoritative");
            assertTrue(receive(shop,buy,PURCHASED,weapon,false,11,() -> {}));
            var bought=shop.frame(owned::contains,11);
            assertEquals(BOMB_AMMO,bought.selected().stock());
            assertEquals(1,bought.selection());
            assertTrue(bought.selected().ammo());
            owned.add(BOMB_AMMO);
            assertEquals(bought,shop.frame(owned::contains,14));
            owned.clear();
            var lost=shop.frame(owned::contains,15);
            assertEquals(BOMB_AMMO,lost.selected().stock());
            assertFalse(lost.selected().ammo(),"A receipt is never durable ownership");
        }
    }
    @Test void browseEdgeAdmitsOneStepBetweenStocksButNoneDuringQuantityReview() {
        var shop=new Rac1ShopScreenCommerce(UUID.randomUUID(),true);
        var flow=shop.flow();
        assertTrue(flow.activationDown(GLFW_KEY_LEFT));
        assertFalse(shop.move(-1));
        flow.release(GLFW_KEY_LEFT);
        assertTrue(flow.activationDown(GLFW_KEY_RIGHT));
        assertTrue(shop.move(1));
        assertFalse(flow.activationDown(GLFW_KEY_RIGHT));
        flow.release(GLFW_KEY_RIGHT);
        assertTrue(flow.activationDown(GLFW_KEY_RIGHT));
        assertFalse(shop.move(1));

        var request=shop.request();
        assertFalse(shop.move(-1));
        var ammo=quote(BOMB_AMMO,AMMO);
        assertTrue(receive(shop,request,QUOTED,ammo,false,1,() -> {}));
        assertTrue(shop.adjust(1));
        assertFalse(shop.move(-1));
        assertEquals(BOMB_AMMO,shop.frame(key -> true,2).selected().stock());
        flow.cancel();
        assertTrue(flow.activationDown(GLFW_KEY_LEFT));
        assertTrue(shop.move(-1));
        assertFalse(flow.activationDown(GLFW_KEY_LEFT));
    }

    @Test void missingSyncExpiresAndNewWeaponQuoteSupersedesReceipt() {
        var shop=new Rac1ShopScreenCommerce(UUID.randomUUID(),false);
        var weapon=quote(BLASTER,WEAPON);
        var buy=confirm(shop,weapon);
        assertTrue(receive(shop,buy,PURCHASED,weapon,false,11,() -> {}));
        assertTrue(shop.frame(key -> false,12).selected().ammo());
        assertFalse(shop.frame(key -> false,51).selected().ammo());
        buy=confirm(shop,weapon);
        assertTrue(receive(shop,buy,PURCHASED,weapon,false,55,() -> {}));
        assertTrue(shop.frame(key -> false,56).selected().ammo());
        var request=shop.request();
        assertTrue(receive(shop,request,QUOTED,quote(BLASTER,WEAPON),false,57,() -> {}));
        shop.flow().cancel();
        assertFalse(shop.frame(key -> false,58).selected().ammo());
    }

    @Test void onlyFirstMatchingFreshAcceptedPurchaseEmitsCueForEachStockAndKind() {
        var stocks=List.of(BLASTER,BOMB_AMMO,DEVASTATOR);
        for (var stock:stocks) for (var kind:Rac1ShopDelivery.Kind.values()) {
            var shop=new Rac1ShopScreenCommerce(UUID.randomUUID(),stocks);
            for (int step=0;step<stocks.indexOf(stock);step++) assertTrue(shop.move(1));
            var quote=quote(stock,kind);
            var requests=new AtomicInteger();
            Runnable cue=() -> {
                assertEquals(Rac1ShopClientFlow.Mode.BROWSE,shop.flow().mode());
                assertNull(shop.flow().quote());
                requests.incrementAndGet();
            };
            var buy=confirm(shop,quote);
            var wrong=new Rac1ShopNetwork.Command(UUID.randomUUID(),buy.sequence(),buy.action(),0,buy.quote());
            assertFalse(receive(shop,wrong,PURCHASED,quote,false,4,cue));
            assertFalse(receive(shop,buy,PURCHASED,quote(stock,kind),false,4,cue));
            assertEquals(0,requests.get());
            assertTrue(receive(shop,buy,PURCHASED,quote,false,5,cue));
            assertFalse(receive(shop,buy,PURCHASED,quote,false,6,cue));
            assertFalse(receive(shop,buy,PURCHASED,quote,true,7,cue));
            assertEquals(1,requests.get());
        }
    }

    @Test void cancelledRejectedAndFirstSeenReplayAreSilentButFreshLateSuccessResolvesUncertain() {
        var shop=new Rac1ShopScreenCommerce(UUID.randomUUID(),true);
        var attempts=new AtomicInteger();
        var weapon=quote(BLASTER,WEAPON);
        var request=shop.request();
        assertTrue(receive(shop,request,QUOTED,weapon,false,0,attempts::incrementAndGet));
        shop.flow().cancel();
        assertFalse(receive(shop,request,PURCHASED,weapon,false,1,attempts::incrementAndGet));
        var buy=confirm(shop,weapon);
        assertTrue(receive(shop,buy,COMMIT_REJECTED,null,false,2,attempts::incrementAndGet));
        shop.flow().cancel();
        buy=confirm(shop,weapon);
        for (int tick=0;tick<120;tick++) shop.flow().tick();
        assertEquals(Rac1ShopClientFlow.Mode.UNCERTAIN,shop.flow().mode());
        assertTrue(receive(shop,buy,PURCHASED,weapon,true,125,attempts::incrementAndGet));
        assertEquals(0,attempts.get());
        assertEquals(Rac1ShopClientFlow.Mode.BROWSE,shop.flow().mode());
        buy=confirm(shop,weapon);
        for (int tick=0;tick<120;tick++) shop.flow().tick();
        assertTrue(receive(shop,buy,PURCHASED,weapon,false,250,attempts::incrementAndGet));
        assertEquals(1,attempts.get());
    }

    private static Rac1ShopPurchases.Quote quote(Rac1ShopOffer stock,Rac1ShopDelivery.Kind kind) {
        return new Rac1ShopPurchases.Quote(UUID.randomUUID(),kind,1,
                kind==WEAPON ? stock.stock().weaponPrice():stock.stock().unitPrice(false),0,
                kind==WEAPON ? stock.stock().weaponFill():1,200,stock);
    }

    private static Rac1ShopNetwork.Command confirm(Rac1ShopScreenCommerce shop,Rac1ShopPurchases.Quote quote) {
        var request=shop.request();
        assertEquals(quote.offer(),request.offer());
        assertTrue(receive(shop,request,QUOTED,quote,false,0,() -> fail("Quote played purchase cue")));
        assertNull(shop.flow().confirm());
        shop.flow().presented(quote.id());
        var buy=shop.flow().confirm();
        assertNotNull(buy);
        return buy;
    }

    private static boolean receive(Rac1ShopScreenCommerce shop,Rac1ShopNetwork.Command request,
                                   Rac1ShopPurchases.Status status,Rac1ShopPurchases.Quote quote,
                                   boolean replay,long tick,Runnable cue) {
        return shop.receive(new Rac1ShopNetwork.Reply(request.token(),request.sequence(),
                new Rac1ShopPurchases.Result(status,quote,replay)),10000,tick,cue);
    }
}
