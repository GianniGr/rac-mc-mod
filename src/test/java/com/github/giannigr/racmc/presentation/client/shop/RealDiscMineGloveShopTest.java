package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.games.rac1.asset.mine.RealDiscMineGloveTest;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Checks the shipping selected-disc commerce source once shared registration is integrated. */
class RealDiscMineGloveShopTest {
    @Test void ntscShop() { check(false); }
    @Test void palShop() { check(true); }

    private static void check(boolean pal) {
        var offer = Arrays.stream(Rac1ShopOffer.values()).filter(o -> o.name().equals("MINE_GLOVE")).findFirst();
        assumeTrue(offer.isPresent(), "Shared Mine Glove commerce wiring is required");
        var revision = pal ? Rac1DiscRevision.PAL_V2_00 : Rac1DiscRevision.NTSC_U_V1_00;
        try {
            var profile = Rac1DiscCatalog.supported().profiles().stream().filter(p -> p.revision() == revision)
                    .findFirst().orElseThrow();
            var loaded = Rac1ShopPreviewSource.load(RealDiscMineGloveTest.readPointer(pal),
                    Rac1DiscIdentity.key(revision, profile));
            var source = loaded.showcase(offer.orElseThrow());
            assertTrue(offer.orElseThrow().previewAvailability());
            assertEquals(190, source.product().id());
            assertEquals(225, source.ammo().id());
            assertEquals(1, Rac1ShopActorDrawing.initial(source.product()));
            assertFalse(Rac1ShopActorDrawing.pose(source.product(), 1, 0).triangles().isEmpty());
            assertFalse(Rac1ShopActorDrawing.pose(source.ammo(), 0, 0).triangles().isEmpty());
            assertEquals(5, source.icons().size());
            assertFalse(Arrays.equals(source.icons().get(0).rgba(), source.icons().get(2).rgba()));
            assertTrue(source.name().length > 0);
            assertArrayEquals(new float[]{0, 0, 2.8f, 0, .3f, -.1f, -.02f, .05f}, source.panel(), .0001f);
            assertArrayEquals(new float[]{0, 0, 0, 0, 0, 0, -.2f, 0,
                    0, 0, 0, 0, .5235988f, 0, 0, 0, 1, -.05f, .2f, 0}, source.holograms(), .0001f);
        } catch (org.opentest4j.TestAbortedException unconfigured) {
            throw unconfigured;
        } catch (Exception failure) {
            fail("Private Mine Glove shop fixture failed (" + failure.getClass().getSimpleName()
                    + " at " + failure.getStackTrace()[0] + ")");
        }
    }
}
