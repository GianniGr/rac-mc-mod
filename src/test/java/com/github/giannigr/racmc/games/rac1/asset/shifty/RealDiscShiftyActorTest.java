package com.github.giannigr.racmc.games.rac1.asset.shifty;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import java.io.IOException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

/** Opt-in proof of the actual actor importer. Only the local, fully verified image is read. */
class RealDiscShiftyActorTest {
    @TempDir Path temp;

    @Test
    @EnabledIfEnvironmentVariable(named = "RACMC_P103_NTSC", matches = ".+")
    void ntscRilgarActor() throws Exception {
        verify("RACMC_P103_NTSC", Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "RACMC_P103_PAL", matches = ".+")
    void palRilgarActor() throws Exception {
        verify("RACMC_P103_PAL", Rac1DiscRevision.PAL_V2_00);
    }

    private void verify(String input, Rac1DiscRevision revision) throws Exception {
        Path image = Path.of(System.getenv(input));
        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == revision).findFirst().orElseThrow();
        try (var manager = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("media.properties"))) {
            manager.select(image);
            long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);
            while (manager.completedAttempts() == 0 && System.nanoTime() < deadline) Thread.sleep(25);
            assertTrue(manager.isReady(), "Full retail validation failed");
            try (var lease = manager.lease(image, Rac1DiscIdentity.key(revision, profile))) {
                var art = ShiftyActorArt.read(lease);
                assertEquals(revision, lease.revision());
                assertEquals(925, art.model().classNumber());
                assertEquals(13, art.headJoint());
                assertEquals(6, art.neckJoint());
                assertTextures(art);
                assertPoses(art);
                manager.invalidateLeases();
                assertFalse(lease.isCurrent());
                assertThrows(IOException.class, () -> ShiftyActorArt.read(lease));
            }
            assertEquals(1, manager.completedAttempts(), "Actor loading must not rehash the ISO");
        }
    }

    private static void assertTextures(ShiftyActorArt art) throws Exception {
        String[] expected = {
                "64800876a9460164085c6acf3c41abf733f3cc1f1b10f0aeb3e88113db8a356d",
                "eb74dcc076efb43f60b355757cfd5925429a86f49c57c19e1e282d686700b233",
                "328a694b063a90bb4d9594f94c5424f81f44f58572f0f517ed3204505cd160ee"
        };
        var digest = MessageDigest.getInstance("SHA-256");
        for (int slot = 0; slot < expected.length; slot++) {
            var texture = art.model().textures()[slot];
            assertEquals(expected[slot], HexFormat.of().formatHex(digest.digest(texture.pixels())));
        }
    }

    private static void assertPoses(ShiftyActorArt art) {
        var rest = ShiftyWorldPose.skin(art, 0, 0, true, 0, 0);
        assertArrayEquals(rest, ShiftyWorldPose.skin(art, 0, 1, true, 0, 0));
        var fidget = art.model().animations()[1];
        int wait = ShiftyWorldPose.restSeconds(0);
        assertArrayEquals(rest, ShiftyWorldPose.skin(art, 0, wait, true, 0, 0), .00001f);
        var gesture = ShiftyWorldPose.skin(art, 0, wait + 2, true, 0, 0);
        assertArrayEquals(Rac1AnimationEvaluator.evaluate(art.model().skeleton(), fidget, 2, 1), gesture);
        assertFalse(Arrays.equals(rest, gesture), "Fidget must move the original rig");
        double fidgetEnd = wait + (double) fidget.times()[fidget.keyCount() - 1];
        assertArrayEquals(rest, ShiftyWorldPose.skin(art, 0, fidgetEnd, true, 0, 0));
        assertArrayEquals(gesture, ShiftyWorldPose.skin(art, 0, wait + 2, true, 60, 25));

        var look = ShiftyWorldPose.skin(art, 0, 0, false, 60, 25);
        assertArrayEquals(joint(rest, 0), joint(look, 0));
        assertArrayEquals(joint(rest, 81), joint(look, 81));
        assertFalse(Arrays.equals(joint(rest, 6), joint(look, 6)));
        assertFalse(Arrays.equals(joint(rest, 13), joint(look, 13)));
        assertFalse(Arrays.equals(joint(rest, 14), joint(look, 14)));
        var mesh = art.model().mesh();
        float[] vertices = new float[mesh.positions().length];
        float[] normals = new float[vertices.length];
        Rac1AnimationEvaluator.pose(mesh, look, vertices, normals);
        for (float position : vertices) assertTrue(Float.isFinite(position));
        for (float normal : normals) assertTrue(Float.isFinite(normal));
    }

    private static float[] joint(float[] matrices, int index) {
        int at = index * Rac1AnimationEvaluator.MATRIX_SIZE;
        return Arrays.copyOfRange(matrices, at, at + Rac1AnimationEvaluator.MATRIX_SIZE);
    }
}
