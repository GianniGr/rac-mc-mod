package com.github.giannigr.racmc.games.rac1.asset.shiptravel;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.CaptionText;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Vec4;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

/** Opt-in; only digests and non-identifying numeric samples leave the verified local lease. */
class RealDiscShipTravelMediaTest {
    @TempDir Path config;

    @Test
    @EnabledIfEnvironmentVariable(named = "RACMC_P62_NTSC", matches = ".+")
    void ntsc() throws Exception {
        verify("RACMC_P62_NTSC", "NTSC-U v1.00|SCUS_971.99|aee9275384f739c9b24cd5de6f7e200292db7b01",
                4_214_095_872L, 60, "45da9ffad89ebfcc796af2d3a956ee7d493451322b3476d7b40afa23208874f8",
                "b7b7c9964479f302");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "RACMC_P62_PAL", matches = ".+")
    void pal() throws Exception {
        verify("RACMC_P62_PAL", "PAL v2.00|SCES_509.16|ef304c641c7cd426ba492707dda5974679befbc0",
                4_214_784_000L, 50, "09d0513ad6e24478e9849844e53ebec00c0098df0671c4d93342fe9fa8107174",
                "bc3a6ece2ec997d1");
    }

    private void verify(String input, String key, long imageBytes, int rate, String archiveHash,
                        String captionHash) throws Exception {
        var path = Path.of(System.getenv(input));
        try (var manager = new Rac1MediaManager(new Rac1DiscValidator(), config.resolve("media.properties"))) {
            assertThrows(IOException.class, () -> manager.lease(path, key));
            manager.select(path);
            long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);
            while (manager.completedAttempts() == 0 && System.nanoTime() < deadline) Thread.sleep(25);
            assertTrue(manager.isReady(), "Full retail validation failed");
            assertEquals(imageBytes, manager.bytesRead());
            ShipTravelMedia media;
            try (var lease = manager.lease(path, key)) {
                assertEquals(imageBytes, lease.imageSizeBytes());
                assertEquals(key, lease.discKey());
                assertEquals(archiveHash, sha256(TransitionArchive.read(lease)));
                assertThrows(IllegalArgumentException.class, () -> ShipTravelMedia.load(lease, 7));
                media = ShipTravelMedia.load(lease, 4);
                var defaultMedia = ShipTravelMedia.load(lease, 1);
                verifyArrivals(defaultMedia, 19);
                var aridiaEnglish = defaultMedia.arrival(Rac1ArtLevel.ARIDIA);
                verifyAridia(aridiaEnglish, aridiaEnglish.caption(), 21, CaptionText.NONE, true);
                verifyAridia(ShipTravelMedia.load(lease, 2).arrival(Rac1ArtLevel.ARIDIA),
                        aridiaEnglish.caption(), 40, CaptionText.NONE, false);
                verifyAridia(ShipTravelMedia.load(lease, 3).arrival(Rac1ArtLevel.ARIDIA),
                        aridiaEnglish.caption(), 59, CaptionText.ARIDIA_GERMAN, true);
                verifyAridia(media.arrival(Rac1ArtLevel.ARIDIA), aridiaEnglish.caption(), 78,
                        rate == 60 ? CaptionText.ARIDIA_SPANISH : CaptionText.NONE, rate == 60);
                verifyAridia(ShipTravelMedia.load(lease, 5).arrival(Rac1ArtLevel.ARIDIA),
                        aridiaEnglish.caption(), 97, CaptionText.NONE, false);
                assertEquals("b7b7c9964479f302", originalGsDigest(
                        defaultMedia.arrival(Rac1ArtLevel.NOVALIS).caption()));
                assertTrue(lease.isCurrent(), "Loader borrows rather than closes the lease");
            }
            assertEquals(manager.generation(), media.generation());
            assertEquals(1, manager.completedAttempts(), "Producer does not revalidate the disc");
            try (var obsolete = manager.lease(path, key)) {
                manager.invalidateLeases();
                assertThrows(IOException.class, () -> ShipTravelMedia.load(obsolete, 1));
            }
            assertNotEquals(manager.generation(), media.generation());
            assertEquals(rate, media.ticksPerSecond());
            verifyDetached(media, captionHash);
            verifyCanopy(media);
            System.out.printf("%s verifiedBytes=%d transitionSHA256=%s localeEntry=77 captionRawGsPrefix=%s%n",
                    key.split("\\|", 2)[0], imageBytes, archiveHash, captionHash);
        }
    }

    private static void verifyAridia(ShipTravelMedia.ArrivalArtwork artwork, Rac1Texture english, int entry,
                                     CaptionText replacement, boolean matchesEnglish) throws Exception {
        assertEquals(128, artwork.planet().width());
        assertEquals(128, artwork.planet().height());
        assertEquals("043c02502c9825b9cb54752480936c95fdae9dd32d63308bbca61a9f833239f2",
                sha256(artwork.planet().pixels()));
        assertEquals(256, artwork.caption().width());
        assertEquals(32, artwork.caption().height());
        assertEquals(entry, artwork.captionEntry());
        assertEquals(replacement, artwork.captionText());
        assertEquals(matchesEnglish, java.util.Arrays.equals(english.pixels(), artwork.caption().pixels()));
    }

    private static void verifyDetached(ShipTravelMedia media, String captionHash) throws Exception {
        int[] duration = {238, 278, 218, 238, 148};
        int[] samples = {91280, 113344, 91280, 91280, 52192};
        String[] pcm = {"313011ae1e4f2c86", "9927cacdce83fad3", "70647df218c890d0",
                "54b65fc6c4e550cc", "55dc6744b7979061"};
        for (int id = 0; id < duration.length; id++) {
            var variant = media.variant(id);
            assertEquals(duration[id], variant.endTickExclusive());
            assertEquals(97, variant.chunks().getFirst().cameras().size());
            assertEquals(49, variant.chunks().getFirst().keys().size());
            assertEquals(id, variant.cue().id());
            assertEquals(1, variant.cue().rawTick());
            assertEquals(22050, variant.cue().sampleRate());
            short[] mono = variant.cue().pcm();
            assertEquals(samples[id], mono.length);
            var bytes = ByteBuffer.allocate(mono.length * 2).order(ByteOrder.LITTLE_ENDIAN);
            bytes.asShortBuffer().put(mono);
            assertEquals(pcm[id], sha256(bytes.array()).substring(0, 16));
            for (int tick = 0; tick < duration[id]; tick++) {
                assertEquals(id == 3 && tick == 121, variant.camera(tick).cut());
            }
            for (int classId = 531; classId <= 533; classId++) {
                checkRig(variant, media.rig(classId));
            }
        }
        var approach = media.variant(4);
        for (int tick : new int[] {0, 1, 61, 95, 96, 147}) {
            var camera = approach.camera(tick);
            assertEquals(-203.891647f, camera.eye().x(), .00001f);
            assertEquals(1.692969f, camera.euler().x(), .00001f);
            assertEquals(.3192f, camera.storedHorizontalHalfTangent(), .00001f);
            assertEquals(.63f, camera.horizontalHalfTangent());
            assertEquals(.63f, camera.skyHorizontalHalfTangent());
            assertTrue(camera.forward().y() < -.98);
            assertTrue(camera.up().z() > .98);
        }
        assertEquals(0, approach.scenery(60).captionAlpha());
        assertEquals(1f / 64f, approach.scenery(61).captionAlpha());
        assertEquals(1, approach.scenery(124).captionAlpha());
        assertEquals(1, approach.actor(92, 531).scale() / media.rig(531).classScale());
        assertEquals(55f / 56, approach.actor(93, 531).scale() / media.rig(531).classScale(), .00001f);
        assertEquals(-199.502487f, approach.actor(60, 531).position().x(), .0001f);
        assertEquals(-212.922562f, approach.chunks().get(1).keys().getFirst().position().x(), .0001f);
        assertEquals(-.045868f, approach.chunks().getFirst().keys().get(31).quaternions().get(1).z(), .000001f);
        assertTrue(approach.scenery(0).planetQuad().isPresent());
        assertTrue(media.variant(0).scenery(0).planetQuad().isEmpty());
        assertEquals(-24f * media.ticksPerSecond(), media.variant(0).scenery(0).skyTransforms().getFirst().origin().x());
        assertThrows(IndexOutOfBoundsException.class, () -> approach.camera(148));
        assertThrows(IndexOutOfBoundsException.class, () -> approach.actor(-1, 531));
        int[] vertices = {678, 917, 917, 917, 917, 917};
        assertEquals(6, media.sky().size());
        for (int i = 0; i < vertices.length; i++) {
            var shell = media.sky().get(i);
            assertEquals(768, shell.mesh().triangleCount());
            assertEquals(vertices[i], shell.mesh().vertexCount());
            assertEquals(vertices[i], shell.vertexArgb().length);
            assertEquals(i > 0, shell.texture().isPresent());
        }
        verifyArrivals(media, 76);
        var novalis = media.arrival(Rac1ArtLevel.NOVALIS);
        assertEquals("be6bbcbf5582be2f", originalGsDigest(novalis.planet()));
        assertEquals(captionHash, originalGsDigest(novalis.caption()));
        assertEquals(32, media.trailTexture().width());
        assertEquals(64, media.canopyTexture().width());
    }

    private static void verifyArrivals(ShipTravelMedia media, int languageBase) throws Exception {
        var planets = new HashSet<String>();
        var captions = new HashSet<String>();
        for (var destination : Rac1ArtLevel.values()) {
            var arrival = media.arrival(destination);
            assertEquals(languageBase + destination.number(), arrival.captionEntry());
            if (destination != Rac1ArtLevel.ARIDIA) assertEquals(CaptionText.NONE, arrival.captionText());
            assertTrue(planets.add(originalGsDigest(arrival.planet())), destination + " reused a planet");
            assertTrue(captions.add(originalGsDigest(arrival.caption())), destination + " reused a caption");
        }
    }

    private static void verifyCanopy(ShipTravelMedia media) throws Exception {
        int[] points = {39, 49, 42};
        int[] faces = {24, 48, 30};
        String[] pointHashes = {"c8adc0f84e3db40381670d7fbd84b2706aa61bbbf9ad8087e8d3b17b247b7513",
                "9bee01ca3c11bcd0d08cf9177c61e79f20fc50314e395cae429ed52065f0067f",
                "2f9629243c0097aca2a557ef15042ef8753592cf33b568dbc9e00ae5f6fb0d6a"};
        String[] normalHashes = {"4e675510406649b4debe207a2639f976f5f8702770b0783525bf2183c6730477",
                "da59d4d2e1a27ef48d32d8a9a22e70f87297619197958b58db2fabe2ed6e3bf2",
                "f00ade4c2637b7e17aae9010a3e7062db49124ad37e117c0b02b76ecb8fc1e93"};
        String[] topologyHashes = {"fea8cdc5c57694a01e4a3cab0076a0def40998eeac9845e1ec7ddc764aced111",
                "227606d026ecba73857f510c2aa01adcd2c2b2b818e50cd38a38bd171bb04a35",
                "dcc452a640cc81c2a50e5d2ab45b7298bfea35249684a470bfa11a0f08aa7f0c"};
        var colours = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < points.length; i++) {
            int classId = 531 + i;
            var geometry = media.canopyGeometry(classId).orElseThrow();
            assertEquals(points[i], geometry.points().size());
            assertEquals(points[i], geometry.normals().size());
            assertEquals(faces[i], geometry.quads().size());
            assertEquals(pointHashes[i], sha256(vectors(geometry.points())));
            assertEquals(normalHashes[i], sha256(vectors(geometry.normals())));
            var topology = ByteBuffer.allocate(16 * faces[i]).order(ByteOrder.LITTLE_ENDIAN);
            for (var quad : geometry.quads()) {
                topology.putInt(quad.a()).putInt(quad.b()).putInt(quad.c()).putInt(quad.d());
            }
            assertEquals(topologyHashes[i], sha256(topology.array()));
            colours.putInt(geometry.packedGsRgba());
            var socket = media.variant(4).actor(60, classId).canopy();
            var axis = socket.xAxis();
            assertEquals(1, axis.x() * axis.x() + axis.y() * axis.y() + axis.z() * axis.z(), .001);
        }
        assertEquals("b3103c40e345eb52bdc9c209765cbe40936fce0f656762c0f48b316728f86e21", sha256(colours.array()));
    }

    private static byte[] vectors(List<Vec4> vectors) {
        var bytes = ByteBuffer.allocate(vectors.size() * 16).order(ByteOrder.LITTLE_ENDIAN);
        for (var v : vectors) bytes.putFloat(v.x()).putFloat(v.y()).putFloat(v.z()).putFloat(v.w());
        return bytes.array();
    }

    private static void checkRig(ShipTravelMedia.Variant variant, ShipTravelMedia.Rig rig) {
        int index = rig.classId() - 531;
        int[] joints = {27, 28, 38};
        int[] canopy = {18, 16, 4};
        int[] left = {5, 19, 30};
        int[] right = {24, 20, 31};
        assertEquals(joints[index], rig.skeleton().jointCount());
        assertEquals(canopy[index], rig.jointLists().get(0).chain()[4]);
        assertEquals(left[index], rig.jointLists().get(1).chain()[4]);
        assertEquals(right[index], rig.jointLists().get(2).chain()[4]);
        var actor = variant.actor(60, rig.classId());
        assertNotEquals(actor.trailFirst().left(), actor.trailFirst().right());
        assertNotEquals(actor.trailFirst().left(), actor.trailSecond().left());
        var canonical = rig.closedPose();
        int joint = 0;
        for (var q : variant.chunks().getFirst().keys().get(31).quaternions()) {
            canonical.rotations()[joint++] = q.x();
            canonical.rotations()[joint++] = q.y();
            canonical.rotations()[joint++] = q.z();
            canonical.rotations()[joint++] = q.w();
        }
        assertArrayEquals(Rac1AnimationEvaluator.evaluate(rig.skeleton(), canonical, 0, 1), actor.skinMatrices());
        var snapshot = actor.skinMatrices();
        snapshot[0] = Float.NaN;
        assertTrue(Float.isFinite(actor.skinMatrices()[0]));
        var mesh = rig.mesh();
        float[] positions = new float[mesh.positions().length];
        float[] normals = new float[mesh.normals().length];
        Rac1AnimationEvaluator.pose(mesh, actor.skinMatrices(), positions, normals);
        assertTrue(positions.length > 900);
        for (float position : positions) assertTrue(Float.isFinite(position));
    }

    private static String originalGsDigest(Rac1Texture texture) throws Exception {
        byte[] pixels = texture.pixels();
        byte[] rgba = new byte[pixels.length];
        for (int i = 0; i < pixels.length; i += 4) {
            System.arraycopy(pixels, i + 1, rgba, i, 3);
            int alpha = Byte.toUnsignedInt(pixels[i]);
            rgba[i + 3] = (byte) (alpha == 255 ? 128 : alpha / 2);
        }
        return sha256(rgba).substring(0, 16);
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
