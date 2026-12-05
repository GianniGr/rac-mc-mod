package com.github.giannigr.racmc.presentation.client.pda;

import com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Arrays;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

import static com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer.BOMB_AMMO;
import static org.junit.jupiter.api.Assertions.*;

class Rac1PdaBrowseScenesTest {
    @Test void elevenOffersPrepareOneAtATimeAndWarmNavigationReusesExactLayers() {
        var scenes = new Rac1PdaBrowseScenes<Rac1PdaAmmoRow>();
        var prepared = new ArrayList<Rac1PdaAmmoRow>();
        var released = new ArrayList<Rac1PdaAmmoRow>();
        Function<Rac1PdaAmmoRow, Rac1PdaAmmoRow> prepare = row -> {
            prepared.add(row);
            return row;
        };
        var offers=Arrays.stream(Rac1ShopOffer.values()).filter(offer -> offer.permitted(true)).toList();
        assertEquals(11,offers.size());
        var first=new Rac1PdaAmmoRow(offers,0);
        var last=new Rac1PdaAmmoRow(offers,10);
        assertNull(scenes.visible(first));
        scenes.prepareNext(first,prepare,released::add);
        assertEquals(List.of(first),prepared);
        assertEquals(first,scenes.visible(first).row());
        assertEquals(first,scenes.visible(last).row(),"A cold move retains the last complete pair");
        scenes.prepareNext(last,prepare,released::add);
        assertEquals(List.of(first,last),prepared,"Requested offer warms ahead of neighbors");
        assertEquals(last,scenes.visible(last).row());
        for (int i=2;i<offers.size();i++) {
            scenes.prepareNext(last,prepare,released::add);
            assertEquals(i+1,prepared.size());
        }
        for (int i=10;i>=0;i--) {
            var selection=new Rac1PdaAmmoRow(offers,i);
            var frame=scenes.visible(selection);
            assertEquals(selection,frame.row());
            assertSame(frame.row(),frame.layers());
            scenes.prepareNext(selection,prepare,released::add);
        }
        assertEquals(11,prepared.size());
        assertTrue(released.isEmpty());
        scenes.clear(released::add);
        scenes.clear(released::add);
        assertEquals(11,released.size());
        assertTrue(released.containsAll(prepared));
    }

    @Test void ownershipChangesReplaceFramesAndFailingPreparationCanBeRetried() {
        var scenes = new Rac1PdaBrowseScenes<Rac1PdaAmmoRow>();
        var released = new ArrayList<Rac1PdaAmmoRow>();
        var bombOnly = new Rac1PdaAmmoRow(List.of(BOMB_AMMO), 0);
        scenes.prepareNext(Rac1PdaAmmoRow.EMPTY,row -> fail("Empty catalog does not warm layers"),released::add);
        assertNull(scenes.visible(Rac1PdaAmmoRow.EMPTY));
        scenes.prepareNext(bombOnly,Function.identity(),released::add);
        assertEquals(bombOnly,scenes.visible(bombOnly).row());
        var next=new Rac1PdaAmmoRow(List.of(Rac1ShopOffer.BLASTER,BOMB_AMMO),1);
        assertNull(scenes.visible(next),"A different roster cannot reuse old focus");
        assertThrows(IllegalStateException.class, () -> scenes.prepareNext(next,row -> {
            throw new IllegalStateException("Synthetic upload failure");
        },released::add));
        assertNull(scenes.visible(next));
        assertEquals(List.of(bombOnly),released);
        scenes.prepareNext(next,Function.identity(),released::add);
        assertEquals(next,scenes.visible(next).row());
        scenes.clear(released::add);
        assertEquals(List.of(bombOnly,next),released);
        assertNull(scenes.visible(next),"A closed/reloaded screen cannot publish its former textures");
    }
}
