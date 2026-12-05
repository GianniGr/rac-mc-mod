package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.DiscProfile;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscImage;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Source kiosk and owned PDA share this original showcase. Runs when T44's shared wiring is installed. */
public final class DecoyCatalogEvidence {
    private DecoyCatalogEvidence() {}

    public static void verify(Rac1DiscImage image, DiscProfile profile) throws Exception {
        var binding = Arrays.stream(Rac1ShopOffer.values()).filter(offer -> offer.name().equals("DECOY_GLOVE")).findFirst();
        if (binding.isEmpty()) return;
        var key = Rac1DiscIdentity.key(image.revision(), profile);
        var catalog = Rac1ShopPreviewSource.readValidated(image, key, null, Rac1ShopImportProfile.disabled());
        var art = catalog.showcase(binding.orElseThrow());
        assertEquals(562, art.product().id());
        assertEquals(1449, art.ammo().id());
        assertEquals(1, Rac1ShopActorDrawing.initial(art.product()));
        assertFalse(Rac1ShopActorDrawing.pose(art.product(), 1, 0).triangles().isEmpty());
        assertFalse(Rac1ShopActorDrawing.pose(art.ammo(), 0, 0).triangles().isEmpty());
        assertEquals(5, art.icons().size());
        assertFalse(Arrays.equals(art.icons().get(0).rgba(), art.icons().get(2).rgba()));
        assertTrue(art.name().length > 0);
        var offers = List.of(Rac1ShopOffer.BLASTER, Rac1ShopOffer.BOMB_AMMO, Rac1ShopOffer.PYROCITOR,
                Rac1ShopOffer.TESLA_CLAW, binding.orElseThrow());
        var stock = new Rac1ShopCatalogFrame(offers.stream().map(offer -> new Rac1ShopCatalogFrame.Row(offer, false))
                .toList(), offers.size() - 1);
        for (var strip : List.of(new Rac1ShopPreviewDrawing.SceneLayout(catalog, offers.size()).monitor(5),
                Rac1ShopPreviewDrawing.monitor(catalog, 5, offers.size()))) {
            double cell = stock.cellScale(strip);
            assertTrue(cell > 0 && (stock.frameX() + 56) * cell <= strip.width() + .001);
        }
    }
}
