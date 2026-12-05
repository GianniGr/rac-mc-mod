package com.github.giannigr.racmc.presentation.client.pda;

import com.github.giannigr.racmc.presentation.client.Rac1BoltHudLayout;
import com.github.giannigr.racmc.presentation.client.shop.Rac1CommerceScreenText;
import com.github.giannigr.racmc.presentation.client.shop.Rac1ShopLayout;
import com.github.giannigr.racmc.gameplay.shop.Rac1PdaNetwork;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopDelivery;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopPurchases;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;

import static com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer.BLASTER;
import static com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer.BOMB_AMMO;
import static org.junit.jupiter.api.Assertions.*;

class Rac1PdaAmmoRowTest {
    @Test void heldBrowseKeyCannotMoveAgainEvenAfterTheOtherKeyChangesSelection() {
        var ui = commerce(EnumSet.of(BLASTER, BOMB_AMMO));
        var flow = ui.flow();
        int right = GLFW.GLFW_KEY_RIGHT;
        int left = GLFW.GLFW_KEY_LEFT;
        assertTrue(flow.activationDown(right) && ui.move(1));
        assertTrue(flow.activationDown(left) && ui.move(-1));
        assertEquals(BLASTER, ui.row().selected());
        assertFalse(flow.activationDown(right) && ui.move(1), "Repeat is blocked even when a move is possible");
        flow.release(right);
        assertTrue(flow.activationDown(right) && ui.move(1));
        flow.release(right);
        assertFalse(flow.activationDown(right) && ui.move(1), "A fresh press at the end does not move");
        assertEquals(BOMB_AMMO, ui.row().selected());
    }

    @Test void bothAmmoCellsPersistInMonitorFiveWhileFocusAndProductDetailsChange() {
        var ui = commerce(EnumSet.of(BLASTER, BOMB_AMMO));
        assertEquals(5, Rac1PdaAmmoRow.MONITOR);
        assertEquals(List.of(BLASTER, BOMB_AMMO), ui.row().offers());
        assertCell(ui.row(), 0, BLASTER, 12, 8, true);
        assertCell(ui.row(), 1, BOMB_AMMO, 68, 64, false);
        assertEquals("Ammo cap: 200 rounds.",Rac1CommerceScreenText.terms(ui.row().selected(),true,null));
        assertFalse(ui.move(-1));

        assertTrue(ui.move(1));
        assertEquals(BOMB_AMMO, ui.row().selected());
        assertCell(ui.row(), 0, BLASTER, 12, 8, false);
        assertCell(ui.row(), 1, BOMB_AMMO, 68, 64, true);
        assertEquals("Ammo cap: 40 rounds.",Rac1CommerceScreenText.terms(ui.row().selected(),true,null));
        assertFalse(ui.move(1));
        assertTrue(ui.move(-1));
        assertEquals(BLASTER, ui.row().selected());
        assertEquals(Rac1PdaClientFlow.Mode.BROWSE, ui.flow().mode());
        assertNull(ui.flow().quote());
    }

    @Test void zeroAndEachSingleOfferHaveNoPhantomCellAndRetainFocusByOfferOnRefresh() {
        for (var offer : List.of(BLASTER, BOMB_AMMO)) {
            var owned = EnumSet.noneOf(Rac1ShopOffer.class);
            var ui = commerce(owned);
            assertEquals(Rac1PdaAmmoRow.EMPTY, ui.row());
            assertNull(ui.request());
            assertFalse(ui.move(1));
            owned.add(offer);
            assertTrue(ui.refresh());
            assertEquals(List.of(offer), ui.row().offers());
            assertCell(ui.row(), 0, offer, 12, 8, true);
            assertFalse(ui.move(-1));
            assertFalse(ui.move(1));
            owned.add(offer == BLASTER ? BOMB_AMMO : BLASTER);
            assertTrue(ui.refresh());
            assertEquals(offer, ui.row().selected());
            assertFalse(ui.refresh());
            owned.clear();
            assertTrue(ui.refresh());
            assertEquals(Rac1PdaAmmoRow.EMPTY, ui.row());
        }
    }

    @Test void quoteRequoteAndYesStayBoundToTheRenderedSelectionWhilePending() {
        var owned = EnumSet.of(BLASTER, BOMB_AMMO);
        var ui = commerce(owned);
        assertTrue(ui.move(1));
        var selectedRow = ui.row();
        var initial = ui.request().intent();
        assertEquals(BOMB_AMMO, initial.offer());
        assertFalse(ui.move(-1));
        assertFalse(ui.receive(reply(ui, initial.sequence(), quote(BLASTER, 1))));
        assertTrue(ui.receive(reply(ui, initial.sequence(), quote(BOMB_AMMO, 1))));
        assertSame(selectedRow, ui.row());
        assertNull(ui.confirm());
        assertFalse(ui.move(-1));

        var next = ui.adjust(1, 1000).intent();
        assertEquals(BOMB_AMMO, next.offer());
        assertEquals(2, next.quantity());
        var accepted = quote(BOMB_AMMO, 2);
        assertTrue(ui.receive(reply(ui, next.sequence(), accepted)));
        assertEquals(50,ui.flow().quote().price());
        assertEquals("Currently carried: 0 rounds. Ammo cap: 40 rounds.",
                Rac1CommerceScreenText.terms(ui.row().selected(),true,accepted));
        owned.remove(BOMB_AMMO);
        assertFalse(ui.refresh());
        ui.flow().presented(accepted.id());
        assertEquals(accepted.id(), ui.confirm().intent().quote());
        assertSame(selectedRow, ui.row());
        assertNull(ui.confirm());
    }

    @Test void longRowScrollsWithoutWrappingOrBindingTheVisibleIndexAsAnOffer() {
        var ui=commerce(EnumSet.allOf(Rac1ShopOffer.class));
        var offers=ui.row().offers();
        assertEquals(List.of(0,1,3,4,5,6,7,8,9,10,11),offers.stream().map(Rac1ShopOffer::wireId).toList());
        assertFalse(ui.move(-1));
        for (int i=0;i<offers.size();i++) {
            var view=ui.row().viewport(176);
            assertEquals(3,view.rows().size());
            assertEquals(offers.get(i),view.rows().get(view.selection()).stock());
            assertEquals(offers.get(i),ui.row().selected());
            if (i<offers.size()-1) assertTrue(ui.move(1));
        }
        assertFalse(ui.move(1));
        var offer=Rac1ShopOffer.RYNO_AMMO;
        var request=ui.request().intent();
        assertEquals(offer,request.offer());
        assertFalse(ui.receive(reply(ui,request.sequence(),quote(Rac1ShopOffer.DEVASTATOR,1))));
        assertTrue(ui.receive(reply(ui,request.sequence(),quote(offer,1))));
        assertEquals(offer,ui.adjust(1,1_000).intent().offer());
    }

    @Test void compactTermsDoNotReserveAFooterAndClippedTermsCannotBeReviewed() {
        var font=new Font(id -> fail("Synthetic wrap must not read font textures"),false) {
            @Override public List<FormattedCharSequence> split(FormattedText text,int width) {
                return java.util.Collections.nCopies(Math.ceilDiv(text.getString().length()*6,width),
                        FormattedCharSequence.EMPTY);
            }
        };
        assertEquals(240,Rac1CommerceScreenText.layout(font,320,240,"").sceneBottom());
        var terms=Rac1CommerceScreenText.terms(BLASTER,true,quote(BLASTER,1));
        var review=Rac1CommerceScreenText.layout(font,400,240,terms);
        assertTrue(review.fits());
        assertEquals(240-font.lineHeight-4,review.sceneBottom());
        assertFalse(Rac1CommerceScreenText.layout(font,32,25,terms).fits());
    }

    @Test void clickInCroppedScrolledMonitorSelectsItsExactStockAndCannotRetargetAPendingQuote() {
        var owned=EnumSet.allOf(Rac1ShopOffer.class);
        var ui=commerce(owned);
        assertTrue(ui.select(Rac1ShopOffer.RYNO_AMMO));
        var strip=new Rac1ShopLayout.Rectangle(100.2,153.4,176,58);
        var displayed=ui.row().viewport(strip.width());
        var next=ui.row().offers().get(ui.row().offers().size()-3);
        assertNotEquals(ui.row().offers().getFirst(),next);
        for (int sourceHeight:new int[]{416,448}) {
            var viewport=Rac1BoltHudLayout.commerceViewport(335,37,235,sourceHeight);
            var blit=Rac1ShopLayout.Blit.patch(viewport,sourceHeight,100,153,176,58);
            double y=blit.sourceY(blit.y()+blit.height()/2,153,58);
            assertNull(displayed.stockAt(strip,blit.sourceX(blit.x()-1,100,176),y));
            assertEquals(next,displayed.stockAt(strip,blit.sourceX(blit.x()+blit.width()*36/176,100,176),y));
        }
        assertTrue(ui.select(next));
        assertEquals(Rac1PdaClientFlow.Mode.BROWSE,ui.flow().mode());
        assertNull(ui.flow().quote());
        var request=ui.request().intent();
        assertEquals(next,request.offer());
        assertFalse(ui.select(Rac1ShopOffer.RYNO_AMMO));
        assertTrue(ui.receive(reply(ui,request.sequence(),quote(next,1))));
        assertFalse(ui.select(BLASTER));
        assertNull(ui.confirm());
    }

    private static void assertCell(Rac1PdaAmmoRow row, int index, Rac1ShopOffer offer, int iconX, int frameX, boolean selected) {
        var cell = row.cell(index);
        assertEquals(offer, cell.offer());
        assertEquals(iconX, cell.iconX());
        assertEquals(frameX, cell.frameX());
        assertEquals(selected, cell.selected());
    }

    private static Rac1PdaScreenCommerce commerce(EnumSet<Rac1ShopOffer> owned) {
        return new Rac1PdaScreenCommerce(UUID.randomUUID(), owned::contains);
    }

    private static Rac1ShopPurchases.Quote quote(Rac1ShopOffer offer, int quantity) {
        return new Rac1ShopPurchases.Quote(UUID.randomUUID(), Rac1ShopDelivery.Kind.AMMO, quantity,
                (long) quantity * offer.stock().unitPrice(true), 0, quantity, 100, offer);
    }

    private static Rac1PdaNetwork.Reply reply(Rac1PdaScreenCommerce ui, long sequence, Rac1ShopPurchases.Quote quote) {
        return new Rac1PdaNetwork.Reply(ui.flow().token(), sequence,
                new Rac1ShopPurchases.Result(Rac1ShopPurchases.Status.QUOTED, quote, false));
    }
}
