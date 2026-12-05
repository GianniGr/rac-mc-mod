package com.github.giannigr.racmc.games.rac1.asset.bigal;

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

class RealDiscBigAlTest {
    @TempDir Path temp;

    @Test void pal() throws Exception { check("RACMC_P109_PAL", Rac1DiscRevision.PAL_V2_00); }
    @Test void ntsc() throws Exception { check("RACMC_P109_NTSC", Rac1DiscRevision.NTSC_U_V1_00); }

    private void check(String variable, Rac1DiscRevision revision) throws Exception {
        var selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank(), "Private Big Al fixture not supplied");
        var path = Path.of(selection);
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == revision).findFirst().orElseThrow();
        String key = revision.label() + "|" + profile.productCode() + "|" + profile.imageSha1();
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("media.properties"))) {
            assertThrows(IOException.class, () -> media.lease(path, key));
            media.select(path);
            assertTimeoutPreemptively(Duration.ofMinutes(3), () -> {
                while (media.isChecking()) Thread.sleep(25);
            });
            assertTrue(media.isReady(), "full fixture validation did not pass");
            try (var lease = media.lease(path, key)) {
                assertEquals(revision, lease.revision());
                assertEquals(media.generation(), lease.generation());
                var art = BigAlArt.read(lease);
                verify(art);
                media.invalidateLeases();
                assertThrows(IOException.class, () -> BigAlArt.read(lease));
                try (var fresh = media.lease(path, key)) {
                    assertNotEquals(lease.generation(), fresh.generation());
                    fresh.checkValid();
                }
            }
        }
    }

    private static void verify(BigAlArt art) throws Exception {
        var actor = art.actor();
        var mesh = actor.mesh();
        var digest = MessageDigest.getInstance("SHA-256");
        assertEquals(909, actor.classNumber());
        assertEquals(96, actor.skeleton().jointCount());
        assertEquals(3183, mesh.vertexCount());
        assertEquals(3568, mesh.triangleCount());
        assertEquals(2, Arrays.stream(mesh.materials()).distinct().count());
        assertTrue(Arrays.stream(mesh.materials()).allMatch(slot -> slot == 0 || slot == 1));
        assertEquals("6b8c5150eec3e75fe69afb77050f886dc28262d94148bd843a0cf749bf9a3f7f",
                HexFormat.of().formatHex(digest.digest(actor.textures()[0].pixels())));
        assertEquals("46ae22409aaa6a8e3959440cdd013c0f27a96e6cb7967ffb3acbcccdff3c8e73",
                HexFormat.of().formatHex(digest.digest(actor.textures()[1].pixels())));

        var times = art.idle().times();
        assertEquals(.5f, times[times.length - 1], 1e-6f);
        assertArrayEquals(art.skin(0, 45, -20), art.skin(.5f, 45, -20), 1e-6f);
        assertFalse(Arrays.equals(art.skin(0, 0, 0), art.skin(.25f, 0, 0)));
        var positions = new float[mesh.positions().length];
        var normals = new float[positions.length];
        for (int sample = 0; sample <= 30; sample++) {
            float time = .5f * sample / 30;
            var neutral = art.skin(time, 0, 0);
            var turned = art.skin(time, 70, 0);
            var pitched = art.skin(time, 70, 30);
            assertArrayEquals(Arrays.copyOfRange(neutral, 0, 6 * 16),
                    Arrays.copyOfRange(turned, 0, 6 * 16), 1e-6f);
            assertArrayEquals(Arrays.copyOfRange(turned, 0, 10 * 16),
                    Arrays.copyOfRange(pitched, 0, 10 * 16), 1e-6f);
            assertFalse(Arrays.equals(turned, pitched));
            Rac1AnimationEvaluator.pose(mesh, pitched, positions, normals);
            for (int i = 0; i < positions.length; i++) {
                assertTrue(Float.isFinite(positions[i]) && Float.isFinite(normals[i]));
            }
        }
    }
}
