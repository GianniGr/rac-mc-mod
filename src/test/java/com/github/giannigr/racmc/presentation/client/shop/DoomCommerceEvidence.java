package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscImage;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;

/** Same real-disc check can run before or after the independently owned catalog is added. */
public final class DoomCommerceEvidence {
    private DoomCommerceEvidence() {}

    public static void checkInstalledShowcase(Rac1DiscImage image) throws Exception {
        var offer = Arrays.stream(Rac1ShopOffer.values()).filter(o -> o.name().equals("GLOVE_OF_DOOM")).findFirst();
        if (offer.isEmpty()) return;
        var stock = offer.get().stock();
        assertEquals(7, offer.get().wireId());
        assertEquals("Glove of Doom", offer.get().label());
        assertTrue(stock.ordinaryCrate());
        assertArrayEquals(new int[]{7500, 40, 100, 1, 10, 3},
                new int[]{stock.weaponPrice(), stock.unitPrice(false), stock.unitPrice(true),
                        stock.pickupUnits(), stock.cap(), stock.weaponFill()});
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == image.revision()).findFirst().orElseThrow();
        var key = Rac1DiscIdentity.key(image.revision(), profile);
        var source = Rac1ShopPreviewSource.readValidated(image, key, null, Rac1ShopImportProfile.disabled());
        var art = source.showcase(offer.get());
        assertEquals(229, art.product().id());
        assertEquals(223, art.ammo().id());
        assertEquals(1, Rac1ShopActorDrawing.initial(art.product()));
        assertFalse(Rac1ShopActorDrawing.pose(art.product(), 1, 0).triangles().isEmpty());
        assertFalse(Rac1ShopActorDrawing.pose(art.ammo(), 0, 0).triangles().isEmpty());
        assertEquals(5, art.icons().size());
        assertFalse(Arrays.equals(art.icons().get(0).rgba(), art.icons().get(2).rgba()));
        assertEquals(32, art.icons().get(2).width());
        assertTrue(art.name().length > 0);
    }
}
