package com.github.giannigr.racmc.presentation.client.pda;

import com.github.giannigr.racmc.games.rac1.asset.pda.Rac1PdaRemoteAudio.Role;
import com.github.giannigr.racmc.gameplay.shop.Rac1PdaNetwork;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopDelivery;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopPurchases.Quote;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopPurchases.Result;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopPurchases.Status;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.github.giannigr.racmc.presentation.client.pda.Rac1PdaClientFlow.Mode;

class Rac1PdaOriginalCuePolicyTest {
    @Test void immediateAndOrdinaryQuantityCuesStayAudibleAndFastRepeatCrossesFourFrameBoundaries() {
        for (int held=0;held<=16;held++)
            assertTrue(Rac1PdaOriginalCuePolicy.quantityCursor(held),"held ticks "+held);
        for (int held=17;held<=40;held++)
            assertEquals(held%4!=1,Rac1PdaOriginalCuePolicy.quantityCursor(held),"held ticks "+held);
        assertTrue(Rac1PdaOriginalCuePolicy.quantityCursor(0),"A fresh key press does not inherit the throttle");
    }

    @Test void distinguishesInitialDenialLateBuyRejectionAndQuantityRequote() {
        for (var status:new Status[]{Status.INSUFFICIENT,Status.STOCK_CAP}) {
            assertEquals(Role.DENIED,Rac1PdaOriginalCuePolicy.receipt(Mode.WAIT_QUOTE,false,status,true,false));
            assertEquals(Role.SELECT,Rac1PdaOriginalCuePolicy.receipt(Mode.WAIT_BUY,true,status,false,false));
            assertEquals(Role.SELECT,Rac1PdaOriginalCuePolicy.receipt(Mode.UNCERTAIN,true,status,false,false));
            assertNull(Rac1PdaOriginalCuePolicy.receipt(Mode.WAIT_QUOTE,false,status,false,false));
            assertNull(Rac1PdaOriginalCuePolicy.receipt(Mode.UNCERTAIN,false,status,true,false));
            assertNull(Rac1PdaOriginalCuePolicy.receipt(Mode.WAIT_QUOTE,false,status,true,true));
            assertNull(Rac1PdaOriginalCuePolicy.receipt(Mode.WAIT_BUY,true,status,false,true));
        }
    }
    @Test void successOnlyAfterAcceptedBuyReceiptAndNoCueOnReplay() {
        assertEquals(Role.PURCHASE,Rac1PdaOriginalCuePolicy.receipt(Mode.WAIT_BUY,true,Status.PURCHASED,false,false));
        assertEquals(Role.PURCHASE,Rac1PdaOriginalCuePolicy.receipt(Mode.UNCERTAIN,true,Status.PURCHASED,false,false));
        assertNull(Rac1PdaOriginalCuePolicy.receipt(Mode.WAIT_QUOTE,false,Status.PURCHASED,true,false));
        assertNull(Rac1PdaOriginalCuePolicy.receipt(Mode.WAIT_BUY,true,Status.PURCHASED,false,true));
    }
    @Test void noBorrowedPickupSpeechMotionOrOtherFailureDispatch() {
        for (var status:Status.values()) if (status!=Status.INSUFFICIENT && status!=Status.STOCK_CAP && status!=Status.PURCHASED) {
            assertNull(Rac1PdaOriginalCuePolicy.receipt(Mode.WAIT_QUOTE,false,status,true,false),status.name());
            assertNull(Rac1PdaOriginalCuePolicy.receipt(Mode.WAIT_BUY,true,status,false,false),status.name());
        }
    }

    @Test void uncertainBuyRetainsExactPendingActionUntilAValidReceipt() {
        var flow=new Rac1PdaClientFlow(UUID.randomUUID());
        var request=flow.request(1).intent();
        assertFalse(flow.awaitingBuy());
        var quote=new Quote(UUID.randomUUID(),Rac1ShopDelivery.Kind.AMMO,1,10,0,1,200);
        assertTrue(flow.receive(new Rac1PdaNetwork.Reply(flow.token(),request.sequence(),new Result(Status.QUOTED,quote,false))));
        flow.presented(quote.id());
        var buy=flow.confirm().intent();
        for (int tick=0;tick<120;tick++) flow.tick();
        assertEquals(Mode.UNCERTAIN,flow.mode());
        var rejection=new Result(Status.INSUFFICIENT,null,false);
        assertFalse(flow.receive(new Rac1PdaNetwork.Reply(UUID.randomUUID(),buy.sequence(),rejection)));
        assertFalse(flow.receive(new Rac1PdaNetwork.Reply(flow.token(),request.sequence(),rejection)));
        assertTrue(flow.awaitingBuy());
        var matched=new Rac1PdaNetwork.Reply(flow.token(),buy.sequence(),rejection);
        Mode previous=flow.mode();
        boolean awaitingBuy=flow.awaitingBuy();
        assertTrue(flow.receive(matched));
        assertEquals(Role.SELECT,Rac1PdaOriginalCuePolicy.receipt(previous,awaitingBuy,rejection.status(),false,false));
        assertFalse(flow.awaitingBuy());
        assertFalse(flow.receive(matched));
    }
}
