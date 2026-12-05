package com.github.giannigr.racmc.levels.rac1.novalis.mechanism;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Source-mode fit against the actual immutable L01 importer, with no mechanism media read. */
class NovalisMechanismRetailTest {
    @TempDir Path temp;

    @Test
    void ntsc() throws Exception {
        verify("RACMC_COLLISION_NTSC_ISO", Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test
    void pal() throws Exception {
        verify("RACMC_COLLISION_PAL_ISO", Rac1DiscRevision.PAL_V2_00);
    }

    private void verify(String variable, Rac1DiscRevision revision) throws Exception {
        String selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank(), variable + " not supplied");
        var validator = new Rac1DiscValidator();
        var profile = validator.catalog().profiles().stream().filter(p -> p.revision() == revision)
                .findFirst().orElseThrow();
        try (var media = new Rac1MediaManager(validator, temp.resolve("unused-media.properties"))) {
            // Same verified-handle admission as start(), without persisting an ISO selection.
            var begin = Rac1MediaManager.class.getDeclaredMethod("begin", Path.class, boolean.class);
            begin.setAccessible(true);
            begin.invoke(media, Path.of(selection).toAbsolutePath().normalize(), false);
            long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);
            while (media.completedAttempts() == 0 && System.nanoTime() - deadline < 0) {
                Thread.sleep(25);
            }
            assertTrue(media.isReady(), "Full retail admission failed");
            try (var lease = media.lease(media.configuredPath().orElseThrow(), Rac1DiscIdentity.key(revision, profile))) {
                var result = Rac1StaticCollision.load(lease, NovalisLevel.SOURCE_LEVEL_ID, NovalisLevel.EXTERIOR_COLLISION);
                assertEquals("27da02a2ddcbb41775aa544a412737cdf5742aa30af55a3d89fecdd5d285374e",
                        result.geometrySha256());
                for (var passage : NovalisMechanismTrackTest.PASSAGES) {
                    checkPassage(result.mesh(), passage, passage.from(), passage.to());
                    checkPassage(result.mesh(), passage, passage.to(), passage.from());
                }
            }
        }
    }

    private static void checkPassage(TriangleMesh baked, NovalisMechanismTrackTest.Passage passage,
                                     Vec3 from, Vec3 to) {
        var body = NovalisMechanismTrackTest.body(from);
        Vec3 delta = to.subtract(from);
        var baseline = baked.sweep(body, delta);
        assertFalse(baseline.embedded(), passage.toString());
        assertTrue(baseline.contact().isEmpty(), passage.toString());
        assertTrue(NovalisMechanismTrackTest.blocked(passage.targetIds(), body, delta, 0), passage.toString());
        assertFalse(NovalisMechanismTrackTest.blocked(passage.targetIds(), body, delta, 1), passage.toString());
    }
}
