package com.github.giannigr.racmc.client.shop;

import com.github.giannigr.racmc.asset.ryno.RynoArt;
import com.github.giannigr.racmc.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.iso.DiscProfile;
import com.github.giannigr.racmc.iso.Rac1DiscImage;
import com.github.giannigr.racmc.shop.Rac1ShopOffer;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

public class RynoShopPresentationTest {
    @Test void kioskUsesAmmoFrameAndPriceBeforeOwnershipOrQuote() {
        assumeTrue("1".equals(System.getenv("RACMC_P82_COMMERCE")), "R.Y.N.O. catalog wiring not requested");
        var offer = Rac1ShopOffer.valueOf("RYNO_AMMO");
        var screen = new Rac1ShopScreenCommerce(UUID.randomUUID(), List.of(offer, Rac1ShopOffer.TESLA_CLAW));
        var frame = screen.frame(stock -> false, 1);
        assertTrue(frame.rows().get(0).ammo());
        assertEquals(2, frame.rows().get(0).iconFrame());
        assertEquals(20, frame.rows().get(0).price());
        assertFalse(frame.rows().get(1).ammo());
        assertEquals(0, frame.rows().get(1).iconFrame());
        assertEquals(40_000, frame.rows().get(1).price());
        assertFalse(screen.catalog().details(null).toString().contains("Unowned:"));
    }

    public static void retail(Rac1DiscImage checked, DiscProfile profile) throws Exception {
        if (!"1".equals(System.getenv("RACMC_P82_COMMERCE"))) return;
        var key = Rac1DiscIdentity.key(profile.revision(), profile);
        var source = Rac1ShopPreviewSource.readValidated(checked, key, null, Rac1ShopImportProfile.disabled());
        var art = source.showcase(Rac1ShopOffer.valueOf("RYNO_AMMO"));
        assertEquals(RynoArt.LAUNCHER_CLASS, art.product().id());
        assertEquals(RynoArt.AMMO_CLASS, art.ammo().id());
        assertEquals(1, art.ammo().animated().skeleton().jointCount());
        assertEquals(4, art.icons().size());
        assertEquals(-.2f, art.holograms()[6], 1e-6f);
    }
}
