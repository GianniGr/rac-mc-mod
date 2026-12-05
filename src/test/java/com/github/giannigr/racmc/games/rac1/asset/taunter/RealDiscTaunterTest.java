package com.github.giannigr.racmc.games.rac1.asset.taunter;

import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudImporter;
import com.github.giannigr.racmc.presentation.client.taunter.TaunterViewTest;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscImage;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class RealDiscTaunterTest {
    private static final Pattern ISO_PATH = Pattern.compile("(?i)[a-z]:[\\\\/][^\\r\\n]*?\\.iso\\b");
    @Test void ntsc() { check("RACMC_P84_NTSC_POINTER", Rac1DiscRevision.NTSC_U_V1_00); }
    @Test void pal() { check("RACMC_P84_PAL_POINTER", Rac1DiscRevision.PAL_V2_00); }

    private static void check(String variable, Rac1DiscRevision revision) {
        String selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank());
        try (var reader = Files.newBufferedReader(Path.of(selection))) {
            String first = reader.readLine();
            assertNotNull(first);
            assertTrue(first.length() <= 4096);
            var match = ISO_PATH.matcher(first);
            assertTrue(match.find());
            var path = Path.of(match.group());
            assertFalse(match.find());
            try (var checked = new Rac1DiscValidator().inspect(path)) {
                assertTrue(checked.isSupported());
                var image = checked.image();
                assertEquals(revision, image.revision());
                boolean pal = revision == Rac1DiscRevision.PAL_V2_00;
                var tables = Rac1DiscTables.read(image);
                byte[] overlay = overlay(image, tables, 1);
                var item = view(Rac1HudImporter.overlayRange(overlay, (pal ? 0x179fc0 : 0x179f40) + 14 * 0x4c, 0x4c));
                var boot = image.readFile(pal ? "SCES_509.16" : "SCUS_971.99", 8 * 1024 * 1024);
                var price = view(Rac1HudImporter.elfRange(boot, (pal ? 0x1e02b0 : 0x1dffb0) + 14 * 0x18, 0x18));
                var stock = view(Rac1HudImporter.elfRange(boot, pal ? 0x1e0098 : 0x1dfd98, 25 * 4));
                var toc = view(tables.bytes());
                var hud = view(image.readSectors(toc.getInt(0x14f8), toc.getInt(0x14fc)));
                int icon = Short.toUnsignedInt(item.getShort(0x38));
                int record = hud.getInt(4);
                while (record < hud.getInt(8) && Short.toUnsignedInt(hud.getShort(record)) != icon) record += 8;
                assertTrue(record < hud.getInt(8));
                assertEquals(TaunterMedia.CLASS, item.getInt(0x10));
                assertEquals(51, item.getInt(0x24));
                assertEquals(TaunterMedia.ICON, icon);
                assertEquals(2, hud.getShort(record + 2));
                assertEquals(71, hud.getShort(record + 4));
                assertEquals(-1, item.getShort(0x3a));
                assertEquals(2500, price.getInt(0));
                assertEquals(1250, price.getInt(4));
                for (int offset : new int[]{8, 10, 12, 14, 18}) assertEquals(0, price.getShort(offset));
                for (int i = 0; i < 6; i++) assertNotEquals(TaunterMedia.ITEM, stock.getInt(i * 4));
                assertEquals(TaunterMedia.ITEM, stock.getInt(6 * 4));

                int delta = pal ? 0x280 : 0;
                var monitor = view(Rac1HudImporter.overlayRange(overlay, 0x1c8d90 + delta + 14 * 0x30, 0x30));
                var vendor = view(Rac1HudImporter.overlayRange(overlay, 0x1c9db0 + delta + 14 * 0x30, 0x30));
                assertVector(monitor, 0, 0, -1.57f, -2.9f);
                assertVector(monitor, 0x10, -3f, -1.75f, -.19f, .11f);
                assertVector(vendor, 0, 0, .4f, 0);
                assertVector(vendor, 0x10, 0, -(float) Math.PI / 2);
                assertVector(vendor, 0x20, 0, 0, 0);

                // OpenRAC's PAL addresses are for L00 (Veldin), ReRAC's for NTSC L01 (Novalis).
                int lure = pal ? 0x2b7ec0 : 0x2cc830;
                var update = view(Rac1HudImporter.overlayRange(pal ? overlay(image, tables, 0) : overlay,
                        pal ? 0x2b8208 : 0x2ccb78, 0x450));
                int calls = 0;
                for (int i = 0; i < update.capacity(); i += 4) {
                    if (update.getInt(i) == (0x0c000000 | lure >>> 2)) calls++;
                }
                assertEquals(2, calls, "Whistle start and active-cadence call sites in the retail update");

                var profile = Rac1DiscCatalog.supported().profiles().stream()
                        .filter(candidate -> candidate.revision() == revision).findFirst().orElseThrow();
                var media = TaunterMedia.readVerified(image, profile.imageSha1());
                assertEquals(TaunterMedia.CLASS, media.held().classNumber());
                assertEquals(32, media.emblem().width());
                assertEquals(32, media.emblem().height());
                byte[] emblem = media.emblem().pixels();
                for (int i = 0; i < emblem.length; i += 4) assertEquals(255, Byte.toUnsignedInt(emblem[i]));
                assertEquals("257868017c57d188e5238f19bfbe200ff61e19aa666e7a8ce297b2e7195e2f4d",
                        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(emblem)));
                assertAudibleAndVisible(media);
                TaunterViewTest.verifyRetailFit(media.held());
            }
        } catch (Exception failure) {
            fail("Taunter retail fixture failed (" + failure.getClass().getSimpleName() + " at "
                    + failure.getStackTrace()[0] + ")");
        }
    }

    private static ByteBuffer view(byte[] bytes) {
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static byte[] overlay(Rac1DiscImage image, Rac1DiscTables tables, int level) throws Exception {
        var header = Rac1LevelHeader.read(image, tables.levelSector(level));
        var container = Rac1LevelData.read(image, header);
        var sections = view(image.readBytes(container.base(), 8));
        assertTrue(sections.getInt(4) > 0 && sections.getInt(4) <= 4 * 1024 * 1024);
        byte[] binary = image.readBytes(container.base() + sections.getInt(0), sections.getInt(4));
        return WadDecoder.isWad(binary) ? WadDecoder.decode(binary, -1) : binary;
    }

    private static void assertVector(ByteBuffer row, int offset, float... values) {
        for (int i = 0; i < values.length; i++) assertEquals(values[i], row.getFloat(offset + i * 4), 1e-6);
    }

    private static void assertAudibleAndVisible(TaunterMedia media) {
        assertEquals(6, media.whistles().size());
        int[] sampleCounts = {13_076, 25_116, 10_332, 28_000, 38_000, 26_000};
        for (int slot = 0; slot < 6; slot++) {
            var clip = media.whistles().get(slot);
            assertEquals(108 + slot, clip.cueId());
            assertEquals(sampleCounts[slot], clip.loopEnd());
            assertFalse(clip.repeat());
            ByteBuffer pcm = view(clip.pcm());
            int peak = 0;
            while (pcm.hasRemaining()) peak = Math.max(peak, Math.abs((int) pcm.getShort()));
            assertTrue(peak > 128 && clip.gain() > 0, "Original whistle has audible local PCM");
        }
        byte[] ring = media.ring().pixels();
        int visible = 0;
        for (int i = 0; i < ring.length; i += 4) if (ring[i] != 0) visible++;
        assertTrue(visible > 0 && visible < ring.length / 4);
    }
}
