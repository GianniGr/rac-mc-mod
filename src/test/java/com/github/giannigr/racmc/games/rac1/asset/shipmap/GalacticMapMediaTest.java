package com.github.giannigr.racmc.games.rac1.asset.shipmap;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.junit.jupiter.api.Assertions.*;

class GalacticMapMediaTest {
    @Test
    void portraitUsesItsOwnClutIndicesAndRejectsBadExtent() throws Exception {
        var bytes = ByteBuffer.allocate(0x10420).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0, 0x50494632).putInt(8, 512).putInt(12, 128).putInt(16, 0x13);
        bytes.put(0x420, (byte) 8);
        bytes.put(0x20 + 16 * 4, (byte) 70);
        bytes.put(0x20 + 16 * 4 + 3, (byte) 128);
        assertEquals(0xff460000, GalacticMapImporter.decodePortrait(bytes.array()).pixel(0, 0));
        bytes.putInt(12, 256);
        assertThrows(AssetFormatException.class, () -> GalacticMapImporter.decodePortrait(bytes.array()));
    }

    @Test
    void stringsAreLocalToTheirBoundedBlock() throws Exception {
        var bytes = ByteBuffer.allocate(0x70).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(0x10, 0x30).putInt(0x30, 1).putInt(0x34, 28);
        bytes.putInt(0x38, 24).putInt(0x3c, 5);
        bytes.put(0x48, (byte) 'A').put(0x49, (byte) 1).put(0x4a, (byte) 'B');
        assertEquals("A B", GalacticMapImporter.readText(bytes.array(), 0, Set.of(5)).get(5));
        bytes.put(0x4b, (byte) 'C');
        assertThrows(AssetFormatException.class, () -> GalacticMapImporter.readText(bytes.array(), 0, Set.of(5)));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "RACMC_TEST_GALACTIC_MAP_NTSC", matches = ".+")
    void ntscUOriginalMediaThroughVerifiedLease() throws Exception {
        checkRetail("RACMC_TEST_GALACTIC_MAP_NTSC", Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "RACMC_TEST_GALACTIC_MAP_PAL", matches = ".+")
    void palOriginalMediaThroughVerifiedLease() throws Exception {
        checkRetail("RACMC_TEST_GALACTIC_MAP_PAL", Rac1DiscRevision.PAL_V2_00);
    }

    private static void checkRetail(String env, Rac1DiscRevision revision) throws Exception {
        var validator = new Rac1DiscValidator();
        var profile = validator.catalog().profiles().stream().filter(p -> p.revision() == revision)
                .findFirst().orElseThrow();
        // A regular file cannot act as the config's parent. Retain the verified image only in RAM.
        Path config = Path.of(System.getProperty("racmc.projectDir"), "build.gradle", "map-media-test.properties");
        Path input = Path.of(System.getenv(env));
        try (var media = new Rac1MediaManager(validator, config)) {
            media.select(input);
            long timeout = System.nanoTime() + TimeUnit.SECONDS.toNanos(120);
            while (media.completedAttempts() == 0 && System.nanoTime() < timeout) Thread.sleep(10);
            assertTrue(media.isReady(), "Retail verification must succeed");
            assertEquals(1, media.completedAttempts());
            assertEquals(profile.imageSize(), media.bytesRead());
            try (var lease = media.lease(input, Rac1DiscIdentity.key(revision, profile))) {
                var preparation = GalacticMapImporter.read(lease, "en_us");
                var visuals = preparation.visuals();
                assertEquals(revision == Rac1DiscRevision.PAL_V2_00, visuals.pal());
                assertEquals("Galactic Map", visuals.title());
                assertEquals(List.of(1, 2, 3, 4, 6, 5, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18),
                        visuals.destinations().stream().map(GalacticMapAssets.Destination::id).toList());
                var novalis = visuals.destinations().getFirst();
                assertEquals("Novalis", novalis.planet());
                assertEquals("Tobruk Crater", novalis.location());
                assertEquals(80, novalis.x());
                assertEquals(visuals.pal() ? 102 : 95, novalis.y());
                assertEquals("d05b16bf4aee8590", hash(visuals.backdrop().pixels()).substring(0, 16));
                assertEquals("b008b969b643a4fb", hash(visuals.overlay().pixels()).substring(0, 16));
                assertEquals("48902bed7205beff", hash(visuals.dot().pixels()).substring(0, 16));
                assertEquals("c4bd7cb9af783ed8", hash(visuals.ring().pixels()).substring(0, 16));
                assertEquals("8dcef71b9b36007e", hash(novalis.portrait().pixels()).substring(0, 16));
                assertEquals(512, novalis.portrait().width());
                assertEquals(128, novalis.portrait().height());
                assertEquals(18, visuals.destinations().stream().map(d -> hash(d.portrait().pixels())).distinct().count());
                assertEquals(512, visuals.frame().texture().width());
                assertEquals(visuals.pal() ? 448 : 416, visuals.frame().texture().height());
                assertEquals(0, visuals.frame().texture().pixel(0, 0) >>> 24);
                byte[] frame = visuals.frame().texture().pixels();
                int coverage = 0;
                for (int i = 0; i < frame.length; i += 4) if (frame[i] != 0) coverage++;
                assertTrue(coverage > 1_000 && coverage < 100_000, "The original frame has visible bezels");
                assertEquals(visuals.pal() ? new GalacticMapAssets.Region(20, 23, 470, 42)
                        : new GalacticMapAssets.Region(20, 26, 470, 38), visuals.frame().title());
                assertEquals(visuals.pal() ? new GalacticMapAssets.Region(19, 86, 144, 251)
                        : new GalacticMapAssets.Region(19, 83, 144, 227), visuals.frame().list());
                assertEquals(visuals.pal() ? new GalacticMapAssets.Region(182, 86, 307, 197)
                        : new GalacticMapAssets.Region(182, 83, 307, 178), visuals.frame().galaxy());
                assertEquals(visuals.pal() ? new GalacticMapAssets.Region(182, 304, 307, 120)
                        : new GalacticMapAssets.Region(182, 280, 307, 109), visuals.frame().portrait());
                for (var destination : visuals.destinations()) {
                    assertTrue(destination.x() < visuals.frame().galaxy().width());
                    assertTrue(destination.y() < visuals.frame().galaxy().height());
                }
                for (var font : List.of(visuals.regular(), visuals.small(), visuals.large()))
                    assertTrue(font.advance('A') > 0);
                assertClip(preparation, GalacticMapAudio.Cue.OPEN, 275, 17248, "55789d91404cded3");
                assertClip(preparation, GalacticMapAudio.Cue.CURSOR, 273, 1708, "547148b7a9553e98");
                assertClip(preparation, GalacticMapAudio.Cue.BLAST_OFF, 272, 2996, "345a2986e9f62b78");
                for (String locale : List.of("fr_fr", "de_de", "es_es", "it_it")) {
                    var localized = GalacticMapImporter.read(lease, locale).visuals();
                    assertNotEquals(visuals.title(), localized.title());
                    assertEquals(18, localized.destinations().size());
                    assertTrue(localized.destinations().stream().map(GalacticMapAssets.Destination::displayName)
                            .noneMatch(String::isBlank));
                }
                media.invalidateLeases();
                assertFalse(lease.isCurrent());
                assertThrows(IOException.class, () -> GalacticMapImporter.read(lease, "en_us"));
            }
            assertEquals(1, media.completedAttempts(), "Asset loading must not perform another verification");
        }
    }

    private static void assertClip(GalacticMapImporter.Prepared prep, GalacticMapAudio.Cue cue, int cueId,
                                   int samples, String digest) {
        var clip = prep.audio().clips().get(cue);
        assertEquals(cueId, clip.cueId());
        assertEquals(22050, clip.rate());
        assertEquals(samples, clip.pcm().length / 2);
        assertTrue(hash(clip.pcm()).startsWith(digest));
        assertTrue(clip.gain() > 0, "One-shot has positive gain");
    }

    private static String hash(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
