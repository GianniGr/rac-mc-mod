package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.gameplay.shop.*;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.github.giannigr.racmc.gameplay.shop.Rac1ShopPurchases.Status.*;

class Rac1ShopDeniedIntentTest {
    private static Rac1ShopNetwork.Reply reply(Rac1ShopClientFlow flow,long seq,Rac1ShopPurchases.Status status,boolean replay) {
        return new Rac1ShopNetwork.Reply(flow.token(),seq,new Rac1ShopPurchases.Result(status,null,replay));
    }
    @Test void selectedStockRequestsOneDenialOnlyForItsFreshDeliberateInitialReply() {
        for (var stock:List.of(Rac1ShopOffer.BLASTER,Rac1ShopOffer.BOMB_AMMO)) {
            for (var status:List.of(INSUFFICIENT,STOCK_CAP)) {
                var shop=new Rac1ShopScreenCommerce(UUID.randomUUID(),true);
                if (stock==Rac1ShopOffer.BOMB_AMMO) assertTrue(shop.move(1));
                var flow=shop.flow();
                var command=shop.request();
                assertEquals(stock,command.offer());
                assertEquals(1,command.quantity());
                assertFalse(shop.receive(reply(flow,command.sequence()+1,status,false),0));
                assertTrue(shop.receive(reply(flow,command.sequence(),status,true),0));
                assertFalse(shop.receive(reply(flow,command.sequence(),status,false),0));
                assertEquals(0,flow.deniedOpening(),"A replay or late original must not start audio");

                flow.cancel();
                command=shop.request();
                flow.cancel();
                assertFalse(shop.receive(reply(flow,command.sequence(),status,false),0));
                assertEquals(0,flow.deniedOpening());

                command=shop.request();
                var denial=reply(flow,command.sequence(),status,false);
                assertTrue(shop.receive(denial,0));
                assertEquals(status==STOCK_CAP ? Rac1ShopClientFlow.Mode.MAXED:Rac1ShopClientFlow.Mode.DENIED,flow.mode());
                assertFalse(shop.receive(denial,0));
                assertEquals(1,flow.deniedOpening());
            }
        }
    }
    @Test void quantityRefreshDenialOfEitherStockNeverRequestsOpeningAudio() {
        for (var stock:List.of(Rac1ShopOffer.BLASTER,Rac1ShopOffer.BOMB_AMMO)) {
            var shop=new Rac1ShopScreenCommerce(UUID.randomUUID(),true);
            if (stock==Rac1ShopOffer.BOMB_AMMO) assertTrue(shop.move(1));
            var flow=shop.flow();
            var initial=shop.request();
            var quote=new Rac1ShopPurchases.Quote(UUID.randomUUID(),Rac1ShopDelivery.Kind.AMMO,1,
                    stock.stock().unitPrice(false),0,1,200,stock);
            assertTrue(shop.receive(new Rac1ShopNetwork.Reply(flow.token(),initial.sequence(),
                    new Rac1ShopPurchases.Result(QUOTED,quote,false)),100));
            assertTrue(shop.adjust(1));
            var refresh=shop.requote(1);
            assertNotNull(refresh);
            assertEquals(2,refresh.quantity());
            assertTrue(shop.receive(reply(flow,refresh.sequence(),INSUFFICIENT,false),0));
            assertEquals(0,flow.deniedOpening());
        }
    }
    @Test void genuineMaxedOpeningOnceAndFreshSecondOpeningButNotHeldRetryOrDuplicateAck() {
        var f=new Rac1ShopClientFlow(UUID.randomUUID());
        assertTrue(f.activationDown(257)); var command=f.beginBuy();
        assertFalse(f.activationDown(257)); assertNull(f.beginBuy());
        assertTrue(f.receive(reply(f,command.sequence(),STOCK_CAP,false)));
        assertEquals(Rac1ShopClientFlow.Mode.MAXED,f.mode()); assertEquals(1,f.deniedOpening());
        assertFalse(f.receive(reply(f,command.sequence(),STOCK_CAP,false))); assertEquals(1,f.deniedOpening());
        f.cancel(); f.release(257); assertTrue(f.activationDown(257));
        command=f.beginBuy(); f.receive(reply(f,command.sequence(),STOCK_CAP,false));
        assertEquals(2,f.deniedOpening());
    }
    @Test void requoteReplayForeignFailureAndLaterConfirmedPurchaseFailureNeverRequestCue() {
        for (var status:new Rac1ShopPurchases.Status[]{STOCK_CAP,INSUFFICIENT,FULL,STALE_BALANCE,COMMIT_REJECTED}) {
            var f=new Rac1ShopClientFlow(UUID.randomUUID()); var command=f.request(1);
            f.receive(reply(f,command.sequence(),status,false)); assertEquals(0,f.deniedOpening());
        }
        var f=new Rac1ShopClientFlow(UUID.randomUUID()); var command=f.beginBuy();
        f.receive(reply(f,command.sequence(),STOCK_CAP,true)); assertEquals(0,f.deniedOpening());
        f.cancel(); command=f.beginBuy();
        assertFalse(f.receive(new Rac1ShopNetwork.Reply(UUID.randomUUID(),command.sequence(),
                new Rac1ShopPurchases.Result(STOCK_CAP,null,false))));
        assertEquals(0,f.deniedOpening());
        var quote=new Rac1ShopPurchases.Quote(UUID.randomUUID(),Rac1ShopDelivery.Kind.AMMO,1,1,199,1,200);
        f.receive(new Rac1ShopNetwork.Reply(f.token(),command.sequence(),new Rac1ShopPurchases.Result(QUOTED,quote,false)));
        f.presented(quote.id()); command=f.confirm();
        f.receive(reply(f,command.sequence(),INSUFFICIENT,false)); assertEquals(0,f.deniedOpening());
    }
    @Test void successReachingTwoHundredIsNotADeniedOpeningAndInitialPoorUsesSameCue() {
        var f=new Rac1ShopClientFlow(UUID.randomUUID()); var command=f.beginBuy();
        var q=new Rac1ShopPurchases.Quote(UUID.randomUUID(),Rac1ShopDelivery.Kind.AMMO,1,1,199,1,200);
        f.receive(new Rac1ShopNetwork.Reply(f.token(),command.sequence(),new Rac1ShopPurchases.Result(QUOTED,q,false)));
        f.presented(q.id()); command=f.confirm();
        f.receive(new Rac1ShopNetwork.Reply(f.token(),command.sequence(),new Rac1ShopPurchases.Result(PURCHASED,q,false)));
        assertEquals(0,f.deniedOpening());
        command=f.beginBuy(); f.receive(reply(f,command.sequence(),INSUFFICIENT,false));
        assertEquals(1,f.deniedOpening()); assertEquals(Rac1ShopClientFlow.Mode.DENIED,f.mode());
    }
}
