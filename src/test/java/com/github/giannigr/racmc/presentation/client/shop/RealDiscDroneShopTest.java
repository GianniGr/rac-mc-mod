package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.games.rac1.asset.drone.DroneArt;
import com.github.giannigr.racmc.games.rac1.asset.drone.RealDiscDroneTest;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer;
import java.nio.file.Path;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Enabled only on the combined registry/catalog overlay; local images remain read-only. */
@EnabledIfEnvironmentVariable(named = "RACMC_DRONE_TEST_WIRING", matches = "1")
class RealDiscDroneShopTest {
    @Test void ntscShop() { check("RACMC_DRONE_NTSC_PROPERTIES", false); }
    @Test void palShop() { check("RACMC_DRONE_PAL_POINTER", true); }

    private static void check(String variable, boolean pal) {
        String selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank(), "Private Drone Device disc pointer not supplied");
        try (var checked = new Rac1DiscValidator().inspect(RealDiscDroneTest.readPointer(Path.of(selection), pal))) {
            assertTrue(checked.isSupported());
            var image = checked.image();
            var profile = Rac1DiscCatalog.supported().profiles().stream()
                    .filter(disc -> disc.revision() == image.revision()).findFirst().orElseThrow();
            var source = Rac1ShopPreviewSource.readValidated(image, Rac1DiscIdentity.key(image.revision(), profile),
                    null, Rac1ShopImportProfile.disabled());
            var showcase = source.showcase(Rac1ShopOffer.valueOf("DRONE_DEVICE"));
            assertEquals(DroneArt.DRONE_CLASS, showcase.product().id());
            assertEquals(DroneArt.AMMO_CLASS, showcase.ammo().id());
            assertFalse(Rac1ShopActorDrawing.pose(showcase.product(), 0, 0).triangles().isEmpty());
            assertFalse(Rac1ShopActorDrawing.pose(showcase.ammo(), 0, 0).triangles().isEmpty());
            assertEquals(4, showcase.icons().size());
            assertFalse(Arrays.equals(showcase.icons().get(0).rgba(), showcase.icons().get(2).rgba()));
            assertTrue(showcase.name().length > 0);
        } catch (Exception failure) {
            fail("Verified Drone Device shop rejected (" + failure.getClass().getSimpleName()
                    + " at " + failure.getStackTrace()[0] + ")");
        }
    }
}
