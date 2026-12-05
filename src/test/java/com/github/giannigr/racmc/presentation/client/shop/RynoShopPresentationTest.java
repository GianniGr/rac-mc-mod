package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.games.rac1.asset.ryno.RynoArt;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.DiscProfile;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscImage;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopDelivery;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopNetwork;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopPurchases;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

public class RynoShopPresentationTest {
    @Test void kioskUsesAmmoFrameAndPriceOnlyWhileOwned() {
        assumeTrue("1".equals(System.getenv("RACMC_P82_COMMERCE")), "R.Y.N.O. catalog wiring not requested");
        var offer = Rac1ShopOffer.valueOf("RYNO_AMMO");
        var tesla = Rac1ShopOffer.TESLA_CLAW;
        var walloper = Rac1ShopOffer.WALLOPER;
        var screen = new Rac1ShopScreenCommerce(UUID.randomUUID(), List.of(tesla, offer, walloper));
        assertEquals(List.of(tesla, walloper), screen.catalog().rows());
        assertTrue(screen.move(1));
        assertEquals(walloper, screen.catalog().offer());
        assertFalse(screen.move(1));
        assertTrue(screen.refresh(stock -> stock == offer));
        assertEquals(walloper, screen.catalog().offer());
        assertTrue(screen.move(-1));
        var frame = screen.frame(stock -> stock == offer, 1);
        assertSame(offer, frame.selected().stock());
        assertTrue(frame.selected().ammo());
        assertEquals(2, frame.selected().iconFrame());
        assertEquals(20, frame.selected().price());
        assertFalse(frame.rows().get(0).ammo());
        assertEquals(0, frame.rows().get(0).iconFrame());
        assertEquals(40_000, frame.rows().get(0).price());
        assertEquals("Ammo cap: 50 rounds.",Rac1CommerceScreenText.terms(offer,true,null));

        var request = screen.request();
        assertEquals(11, request.offer().wireId());
        var quote = new Rac1ShopPurchases.Quote(UUID.randomUUID(), Rac1ShopDelivery.Kind.AMMO, 1, 20, 0, 1, 100, offer);
        var quoted = new Rac1ShopNetwork.Reply(request.token(), request.sequence(),
                new Rac1ShopPurchases.Result(Rac1ShopPurchases.Status.QUOTED, quote, false));
        assertTrue(screen.receive(quoted, 1_000));
        screen.flow().presented(quote.id());
        assertTrue(screen.refresh(stock -> false));
        assertEquals(List.of(tesla, walloper), screen.catalog().rows());
        assertEquals(tesla, screen.catalog().offer());
        assertNull(screen.flow().confirm());
        assertFalse(screen.receive(quoted, 1_000));
    }

    @Test void removalDuringAnOutstandingKioskQuoteKeepsItsSequenceButDiscardsReview() {
        var offer = Rac1ShopOffer.RYNO_AMMO;
        var screen = new Rac1ShopScreenCommerce(UUID.randomUUID(), List.of(Rac1ShopOffer.BLASTER, offer));
        assertTrue(screen.refresh(stock -> stock == offer));
        assertTrue(screen.move(1));
        var request = screen.request();
        assertTrue(screen.refresh(stock -> false));
        assertEquals(Rac1ShopOffer.BLASTER, screen.catalog().offer());
        assertNull(screen.request(), "Do not replace an in-flight sequence with another offer");
        var quote = new Rac1ShopPurchases.Quote(UUID.randomUUID(), Rac1ShopDelivery.Kind.AMMO, 1, 20, 0, 1, 100, offer);
        assertTrue(screen.receive(new Rac1ShopNetwork.Reply(request.token(), request.sequence(),
                new Rac1ShopPurchases.Result(Rac1ShopPurchases.Status.QUOTED, quote, false)), 1_000));
        assertNull(screen.flow().quote());
        assertNull(screen.flow().confirm());
        assertEquals(request.sequence()+1, screen.request().sequence());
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
