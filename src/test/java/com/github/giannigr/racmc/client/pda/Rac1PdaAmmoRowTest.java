package com.github.giannigr.racmc.client.pda;

import com.github.giannigr.racmc.shop.Rac1PdaNetwork;
import com.github.giannigr.racmc.shop.Rac1ShopDelivery;
import com.github.giannigr.racmc.shop.Rac1ShopOffer;
import com.github.giannigr.racmc.shop.Rac1ShopPurchases;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.lwjgl.glfw.GLFW;

import static com.github.giannigr.racmc.shop.Rac1ShopOffer.BLASTER;
import static com.github.giannigr.racmc.shop.Rac1ShopOffer.BOMB_AMMO;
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
        assertTrue(Rac1PdaOfferFooter.text(ui, ui.row().selected()).getFirst().contains("10 bolts/round; cap 200"));
        assertFalse(ui.move(-1));

        assertTrue(ui.move(1));
        assertEquals(BOMB_AMMO, ui.row().selected());
        assertCell(ui.row(), 0, BLASTER, 12, 8, false);
        assertCell(ui.row(), 1, BOMB_AMMO, 68, 64, true);
        assertTrue(Rac1PdaOfferFooter.text(ui, ui.row().selected()).getFirst().contains("25 bolts/round; cap 40"));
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
        assertTrue(Rac1PdaOfferFooter.text(ui, ui.row().selected()).contains("TOTAL: 50 bolts; quantity: 2"));
        owned.remove(BOMB_AMMO);
        assertFalse(ui.refresh());
        ui.flow().presented(accepted.id());
        assertEquals(accepted.id(), ui.confirm().intent().quote());
        assertSame(selectedRow, ui.row());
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
