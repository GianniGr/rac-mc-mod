package com.github.giannigr.racmc.client.pda;

import com.github.giannigr.racmc.shop.Rac1ShopOffer;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

import static com.github.giannigr.racmc.shop.Rac1ShopOffer.BLASTER;
import static com.github.giannigr.racmc.shop.Rac1ShopOffer.BOMB_AMMO;
import static org.junit.jupiter.api.Assertions.*;

class Rac1PdaBrowseScenesTest {
    @Test void firstAndRepeatedFocusChangesReuseThePreparedFramesForTheSameRow() {
        var commerce = new Rac1PdaScreenCommerce(UUID.randomUUID(), offer -> true);
        var scenes = new Rac1PdaBrowseScenes<Rac1PdaAmmoRow>();
        var prepared = new ArrayList<Rac1PdaAmmoRow>();
        var released = new ArrayList<Rac1PdaAmmoRow>();
        Function<Rac1PdaAmmoRow, Rac1PdaAmmoRow> prepare = row -> {
            prepared.add(row);
            return row;
        };
        assertSame(preparedFrame(commerce, scenes, prepare, released, BLASTER), prepared.getFirst());
        assertEquals(2, prepared.size(), "Both source frames must be ready on the first browse draw");
        for (int i = 0; i < 10; i++) {
            assertTrue(commerce.move(1));
            assertSame(preparedFrame(commerce, scenes, prepare, released, BOMB_AMMO), prepared.getLast());
            assertFalse(commerce.move(1));
            assertTrue(commerce.move(-1));
            assertSame(preparedFrame(commerce, scenes, prepare, released, BLASTER), prepared.getFirst());
            assertFalse(commerce.move(-1));
        }
        assertEquals(2, prepared.size(), "Focus changes do not perform a full-scene composition or texture upload");
        assertTrue(released.isEmpty());
        scenes.clear(released::add);
        scenes.clear(released::add);
        assertEquals(prepared, released);
    }

    @Test void ownershipChangesReplaceFramesAndFailingPreparationCanBeRetried() {
        var scenes = new Rac1PdaBrowseScenes<Rac1PdaAmmoRow>();
        var released = new ArrayList<Rac1PdaAmmoRow>();
        var bombOnly = new Rac1PdaAmmoRow(List.of(BOMB_AMMO), 0);
        assertSame(Rac1PdaAmmoRow.EMPTY, scenes.frame(Rac1PdaAmmoRow.EMPTY, Function.identity(), released::add));
        assertEquals(bombOnly, scenes.frame(bombOnly, Function.identity(), released::add));

        var left = new Rac1PdaAmmoRow(List.of(BLASTER, BOMB_AMMO), 0);
        var right = left.move(1);
        assertThrows(IllegalStateException.class, () -> scenes.frame(right, row -> {
            if (row.selected() == BOMB_AMMO) throw new IllegalStateException("Synthetic upload failure");
            return row;
        }, released::add));
        assertEquals(List.of(Rac1PdaAmmoRow.EMPTY, bombOnly, left), released);
        assertEquals(right, scenes.frame(right, Function.identity(), released::add));
        scenes.clear(released::add);
        assertEquals(List.of(Rac1PdaAmmoRow.EMPTY, bombOnly, left, left, right), released);
    }

    private static Rac1PdaAmmoRow preparedFrame(Rac1PdaScreenCommerce commerce, Rac1PdaBrowseScenes<Rac1PdaAmmoRow> scenes,
                                               Function<Rac1PdaAmmoRow, Rac1PdaAmmoRow> prepare,
                                               List<Rac1PdaAmmoRow> released,
                                               Rac1ShopOffer expected) {
        var frame = scenes.frame(commerce.row(), prepare, released::add);
        assertEquals(expected, frame.selected());
        assertEquals(commerce.row(), frame);
        return frame;
    }
}
