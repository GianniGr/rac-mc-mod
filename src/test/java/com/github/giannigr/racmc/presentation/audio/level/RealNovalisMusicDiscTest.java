package com.github.giannigr.racmc.presentation.audio.level;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** R40's independent PCM hashes and both-direction coordinate probes, using fully verified leases. */
class RealNovalisMusicDiscTest {
    private static final int[] SAMPLES = {
            169_372, 4_911_004, 338_492, 4_741_436, 338_716, 6_604_220, 264_908, 264_908, 264_936
    };
    private static final int[] ONSET = {262, 249, 29, 29, 261, 32, 220, 312, 407};
    private static final List<String> PCM_SHA = List.of(
            "7a85f3782a3e82f3dfa6e87cee0a14b5d9febae0d80a9ff17da6f4f60fd7011f",
            "01307381b31819af61dd466447567cdca8f2a80ef9c6fc165fc35a14933a6e0c",
            "d4c87dc856dfc8f9e44af1fb8e8ff46d7ae0915e21aaa4c6a6ac8ccb4330d346",
            "8d2429727f066f861acf3c470edf11927c9e10d5a59f02333365ffc1ac64121b",
            "92f479498d8c18c72a51a4cd19f03a46824c044acb82daabcae5a81a26f0e92d",
            "b05d4cb15d912f3ee64e3725c253509af4047b9a85a835574ab7f30d5b96bbd4",
            "c8f3e0ce7551a15dc3ceb728557b260db1677cc85ed22dfe34eb864813cb3400",
            "c1e10b4f95629c7a4cb20ac0bdb706443afdb08e78f7cb121415d64580a7fef7",
            "4d50859bb0e41a8524f9b4c94dcc14a755f3d379a99d802feda39a5877763012");

    // R40 measurements.md: local x = -1.25, 0, +1.25; other components zero.
    private static final Vec3[][] CROSSINGS = {
            {new Vec3(9.527742, 66.995226, 2.714852), new Vec3(10.447628, 66.995226, 2.895729),
                    new Vec3(11.367514, 66.995226, 3.076606)},
            {new Vec3(10.429417, 68.903894, 38.096332), new Vec3(10.980053, 68.903894, 38.855085),
                    new Vec3(11.530689, 68.903894, 39.613838)},
            {new Vec3(-5.901017, 66.759652, 0.507746), new Vec3(-6.636593, 66.759652, 1.088981),
                    new Vec3(-7.372168, 66.759652, 1.670217)},
            {new Vec3(-73.222890, 48.697365, -24.643008), new Vec3(-72.844074, 48.697365, -23.785450),
                    new Vec3(-72.465259, 48.697365, -22.927893)}
    };

    @TempDir Path temp;

    @Test void ntscVerifiedInPlace() throws Exception {
        verify("RACMC_NOVALIS_MUSIC_NTSC", Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test void palVerifiedInPlace() throws Exception {
        verify("RACMC_NOVALIS_MUSIC_PAL", Rac1DiscRevision.PAL_V2_00);
    }

    private void verify(String variable, Rac1DiscRevision revision) throws Exception {
        String selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank(), variable + " not supplied");
        var validator = new Rac1DiscValidator();
        var profile = validator.catalog().profiles().stream().filter(p -> p.revision() == revision)
                .findFirst().orElseThrow();
        Path unused = temp.resolve("unused-media.properties");
        try (var media = new Rac1MediaManager(validator, unused)) {
            // Same verified-handle setup as startup; false prevents any config or ISO path write.
            var begin = Rac1MediaManager.class.getDeclaredMethod("begin", Path.class, boolean.class);
            begin.setAccessible(true);
            begin.invoke(media, Path.of(selection).toAbsolutePath().normalize(), false);
            long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);
            while (media.completedAttempts() == 0 && System.nanoTime() < deadline) Thread.sleep(25);
            assertTrue(media.isReady(), "Full retail admission failed");
            try (var lease = media.lease(media.configuredPath().orElseThrow(), Rac1DiscIdentity.key(revision, profile))) {
                assertEquals(revision, lease.revision());
                assertEquals(lease.imageSizeBytes(), media.bytesRead());
                var accepted = new NovalisMusicClient.Selection(lease.sourcePath(), lease.generation());
                var recreated = new NovalisMusicClient.Selection(lease.sourcePath(), lease.generation());
                assertTrue(accepted.admits(accepted, media));
                assertFalse(recreated.admits(accepted, media));
                var visit = NovalisMusicMedia.readVisit(lease);
                var score = visit.music();
                assertAmbience(visit.ambience());
                assertEquals(0, score.openingTrack());
                assertEquals(9, score.pcm().size());
                for (int slot = 0; slot < SAMPLES.length; slot++) {
                    byte[] pcm = score.pcm().get(slot);
                    assertEquals(2 * SAMPLES[slot], pcm.length, "Slot " + slot);
                    int onset = 0;
                    while (onset < pcm.length && pcm[onset] == 0 && pcm[onset + 1] == 0) onset += 2;
                    assertEquals(ONSET[slot], onset / 2, "Slot " + slot);
                    String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(pcm));
                    assertEquals(PCM_SHA.get(slot), sha, "Slot " + slot);
                }
                assertCrossings(score.boxes());
                accepted.retired = true;
                assertFalse(accepted.admits(accepted, media));
                media.invalidateLeases();
                assertFalse(recreated.admits(recreated, media));
                assertThrows(IOException.class, () -> NovalisMusicMedia.read(lease));
                System.out.printf("%s full volume/boot admission; 9 PCM hashes and 8 directional probes match R40%n",
                        revision.label());
            }
        }
        assertFalse(Files.exists(unused));
    }

    private static void assertAmbience(List<NovalisDryAmbience.Emitter> emitters) {
        assertEquals(List.of(0, 1, 2, 3, 4, 5, 10, 11, 12, 13, 14, 15, 16),
                emitters.stream().map(NovalisDryAmbience.Emitter::row).toList());
        var program = emitters.getFirst().program();
        assertEquals(1800, program.initialDelay());
        assertEquals(2400, program.randomDelay());
        assertEquals(8, program.calls().size());
        for (var clip : program.calls()) {
            assertEquals(21, clip.cueId());
            assertFalse(clip.repeat());
            assertTrue(clip.gain() > 0 && clip.loopEnd() > 1000);
        }
        for (var emitter : emitters) {
            assertSame(program, emitter.program());
            assertTrue(emitter.admits(emitter.point(), false));
            Vec3 edge = emitter.point().add(emitter.range() + 0.1, 0, 0);
            assertFalse(emitter.admits(edge, false));
            assertTrue(emitter.admits(edge, true));
            assertFalse(emitter.admits(edge.add(1, 0, 0), true));
        }
        System.out.printf("Novalis local ambience: %d spheres; eight finite cue-21 samples: %s%n",
                emitters.size(), program.calls().stream().map(clip -> clip.loopEnd()).toList());
    }

    private static void assertCrossings(List<NovalisMusicBox> boxes) {
        assertEquals(4, boxes.size());
        for (int i = 0; i < boxes.size(); i++) {
            var box = boxes.get(i);
            for (int j = 0; j < 3; j++) {
                Vec3 local = box.local(CROSSINGS[i][j]);
                assertEquals((j - 1) * 1.25, local.x, 0.000002);
                assertEquals(0, local.y, 0.000002);
                assertEquals(0, local.z, 0.000002);
            }
            assertExit(boxes, CROSSINGS[i], 0, new NovalisMusicBox.Request(0, 8));
            assertExit(boxes, CROSSINGS[i], 2, new NovalisMusicBox.Request(i == 0 ? 4 : 2, i == 0 ? 7 : 6));
        }
    }

    private static void assertExit(List<NovalisMusicBox> boxes, Vec3[] points, int side, NovalisMusicBox.Request request) {
        var route = new NovalisMusicRoute(boxes);
        assertNull(route.sample(points[2 - side]).request());
        assertNull(route.sample(points[1]).request());
        assertEquals(request, route.sample(points[side]).request());
        assertNull(route.sample(points[side]).request());
    }
}
