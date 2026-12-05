package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.games.rac1.asset.visibomb.VisibombMedia;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer;
import java.nio.file.Path;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/** CPU-only storefront profile check for the integrated Visibomb catalog. */
@EnabledIfEnvironmentVariable(named = "RACMC_P81_WIRING", matches = "1")
@EnabledIfEnvironmentVariable(named = "RACMC_P81_IMAGE", matches = ".+")
class RealDiscVisibombShopWiringTest {
    @Test void weaponAndAmmoExposeIndependentOriginalOfferFrames() throws Exception {
        var offer = Arrays.stream(Rac1ShopOffer.values()).filter(candidate -> candidate.wireId() == 10)
                .findFirst().orElseThrow(() -> new IllegalStateException("Missing integrated Visibomb offer"));
        var validator = new Rac1DiscValidator();
        try (var checked = validator.inspect(Path.of(System.getenv("RACMC_P81_IMAGE")))) {
            assertTrue(checked.isSupported(), "A full-image-verified retail revision is required");
            var image = checked.image();
            assertEquals(System.getenv("RACMC_P81_REVISION"), image.revision().name());
            var profile = validator.catalog().profiles().stream()
                    .filter(item -> item.revision() == image.revision()).findFirst().orElseThrow();
            var key = Rac1DiscIdentity.key(image.revision(), profile);
            var source = Rac1ShopPreviewSource.readValidated(image, key, null, Rac1ShopImportProfile.disabled());
            var showcase = source.showcase(offer);
            assertEquals(VisibombMedia.WEAPON_CLASS, showcase.product().id());
            assertEquals(VisibombMedia.AMMO_CLASS, showcase.ammo().id());
            assertEquals(4, showcase.icons().size());
            var weapon = new Rac1ShopCatalogFrame.Row(offer, false);
            var ammo = new Rac1ShopCatalogFrame.Row(offer, true);
            assertEquals(VisibombMedia.WEAPON_OFFER_FRAME, weapon.iconFrame());
            assertEquals(VisibombMedia.AMMO_OFFER_FRAME, ammo.iconFrame());
            assertFalse(Arrays.equals(showcase.icons().get(weapon.iconFrame()).rgba(),
                    showcase.icons().get(ammo.iconFrame()).rgba()));
            var weaponPlacement = Rac1ShopHologram.placement(showcase.holograms(), false, showcase.product());
            var ammoPlacement = Rac1ShopHologram.placement(showcase.holograms(), true, null);
            assertFalse(Arrays.equals(weaponPlacement.position(), ammoPlacement.position()));
        }
    }
}
