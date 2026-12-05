package com.github.giannigr.racmc.games.rac1.asset.helga;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import java.io.IOException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Arrays;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class RealDiscHelgaTest {
    @TempDir Path temp;

    @Test void pal() throws Exception { verify("RACMC_P130_PAL", Rac1DiscRevision.PAL_V2_00); }
    @Test void ntsc() throws Exception { verify("RACMC_P130_NTSC", Rac1DiscRevision.NTSC_U_V1_00); }

    private void verify(String variable, Rac1DiscRevision edition) throws Exception {
        var selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank(), "Private Helga fixture not supplied");
        var path = Path.of(selection);
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == edition).findFirst().orElseThrow();
        String key = edition.label() + "|" + profile.productCode() + "|" + profile.imageSha1();
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("media.properties"))) {
            assertThrows(IOException.class, () -> media.lease(path, key));
            media.select(path);
            assertTimeoutPreemptively(Duration.ofMinutes(3), () -> {
                while (media.isChecking()) Thread.sleep(25);
            });
            assertTrue(media.isReady(), "Full fixture validation failed");
            try (var lease = media.lease(path, key)) {
                assertEquals(edition, lease.revision());
                var art = HelgaArt.read(lease);
                verifyArt(art);
                media.invalidateLeases();
                assertThrows(IOException.class, () -> HelgaArt.read(lease));
                try (var fresh = media.lease(path, key)) {
                    assertNotEquals(lease.generation(), fresh.generation());
                    assertEquals(890, HelgaArt.read(fresh).actor().classNumber());
                }
            }
        }
    }

    private static void verifyArt(HelgaArt art) throws Exception {
        var actor = art.actor();
        var mesh = actor.mesh();
        assertEquals(890, actor.classNumber());
        assertEquals(92, actor.skeleton().jointCount());
        assertEquals(2590, mesh.vertexCount());
        assertEquals(1970, Arrays.stream(mesh.materials()).filter(slot -> slot == 0).count());
        assertEquals(1060, Arrays.stream(mesh.materials()).filter(slot -> slot == 1).count());
        var digest = MessageDigest.getInstance("SHA-256");
        assertEquals("8161f8ea13add249785d7e1b8797ffc977d765cb7219c1821f62d39d3030cdcd",
                HexFormat.of().formatHex(digest.digest(actor.textures()[0].pixels())));
        assertEquals("10ad4cb41cb8f5c126822bbce16b36b5ecb6be114f9a7ed3ae8f315eab6f2e54",
                HexFormat.of().formatHex(digest.digest(actor.textures()[1].pixels())));

        assertEquals(49, art.idle().sourceTiming().headerTimes16().length);
        float duration = art.idle().times()[49];
        assertEquals(49 / 30f, duration, 1e-6f);
        assertArrayEquals(art.skin(0, 60, -20), art.skin(duration, 60, -20), 1e-6f);
        assertFalse(Arrays.equals(art.skin(0, 0, 0), art.skin(.5f, 0, 0)));
        var positions = new float[mesh.positions().length];
        var normals = new float[positions.length];
        for (int sample = 0; sample <= 49; sample++) {
            float time = duration * sample / 49;
            var neutral = art.skin(time, 0, 0);
            var yaw = art.skin(time, 60, 0);
            var pitched = art.skin(time, 60, -20);
            int head = 43 * Rac1AnimationEvaluator.MATRIX_SIZE;
            assertArrayEquals(Arrays.copyOfRange(neutral, 0, head), Arrays.copyOfRange(yaw, 0, head), 1e-6f);
            assertArrayEquals(Arrays.copyOfRange(yaw, 0, head), Arrays.copyOfRange(pitched, 0, head), 1e-6f);
            assertFalse(Arrays.equals(neutral, yaw));
            assertFalse(Arrays.equals(yaw, pitched));
            Rac1AnimationEvaluator.pose(mesh, pitched, positions, normals);
            for (int i = 0; i < positions.length; i++) {
                assertTrue(Float.isFinite(positions[i]) && Float.isFinite(normals[i]));
            }
        }
    }
}
