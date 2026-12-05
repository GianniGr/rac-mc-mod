package com.github.giannigr.racmc.levels.rac1.rilgar.client.taxi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.presentation.client.Rac1ImportedItemPose;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Reuses verified, in-place images. The fixture writes configuration only, never model or texture data. */
final class TaxiRetailArtTest {
    @TempDir Path temp;

    @Test void ntsc() throws Exception {
        verify("RACMC_RILGAR_TAXI_NTSC", Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test void pal() throws Exception {
        verify("RACMC_RILGAR_TAXI_PAL", Rac1DiscRevision.PAL_V2_00);
    }

    private void verify(String setting, Rac1DiscRevision revision) throws Exception {
        var path = System.getenv(setting);
        assumeTrue(path != null && !path.isBlank(), "No approved in-place retail fixture specified");
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == revision).findFirst().orElseThrow();
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("private.properties"))) {
            media.select(Path.of(path));
            long deadline = System.nanoTime() + Duration.ofMinutes(3).toNanos();
            while (media.isChecking() && System.nanoTime() < deadline) Thread.sleep(25);
            assertTrue(media.isReady(), "Retail source failed complete validation");
            try (var lease = media.lease(media.configuredPath().orElseThrow(), Rac1DiscIdentity.key(revision, profile))) {
                var model = TaxiMedia.decode(lease);
                assertEquals(998, model.asset().classNumber());
                assertEquals(3, model.asset().textures().length);
                assertEquals(128, model.asset().textures()[0].width());
                assertEquals(64, model.asset().textures()[1].width());
                assertEquals(32, model.asset().textures()[2].width());
                var bounds = Rac1ImportedItemPose.bounds(model.positions());
                assertEquals(-1.22, bounds[1] * .75, .02, "Wheel/pod underside relative to native pivot");
                assertEquals(.72, bounds[4] * .75, .02, "Upper model skin relative to native pivot");
                assertEquals(4.46, (bounds[3] - bounds[0]) * .75, .02, "Chassis length");
                lease.checkValid();
                media.invalidateLeases();
                assertThrows(IOException.class, () -> TaxiMedia.decode(lease), "Revoked lease must not yield art");
            }
        }
    }
}
