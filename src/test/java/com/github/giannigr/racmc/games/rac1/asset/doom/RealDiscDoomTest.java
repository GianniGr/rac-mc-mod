package com.github.giannigr.racmc.games.rac1.asset.doom;

import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudImporter;
import com.github.giannigr.racmc.presentation.client.doom.DoomProjectionTest;
import com.github.giannigr.racmc.presentation.client.shop.DoomCommerceEvidence;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscImage;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaConfig;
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

/** In-place retail fixture: failures identify the check, never the owner's files. */
class RealDiscDoomTest {
    @Test void ntsc() { check("RACMC_P77_NTSC_POINTER", Rac1DiscRevision.NTSC_U_V1_00); }
    @Test void pal() { check("RACMC_P77_PAL_POINTER", Rac1DiscRevision.PAL_V2_00); }

    private static void check(String variable, Rac1DiscRevision revision) {
        String selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank(), "Private Glove of Doom disc pointer not supplied");
        boolean pal = revision == Rac1DiscRevision.PAL_V2_00;
        try (var checked = new Rac1DiscValidator().inspect(pointer(Path.of(selection), pal))) {
            assertTrue(checked.isSupported(), "Retail media must pass full-image validation");
            var image = checked.image();
            assertEquals(revision, image.revision());
            var media = DoomMedia.readVerified(image);
            assertEquals(pal, media.pal());
            assertEquals(229, media.glove().classNumber());
            assertEquals(230, media.canister().classNumber());
            assertEquals(186, media.bot().classNumber());
            assertEquals(223, media.ammo().classNumber());
            assertEquals(1192, media.flash().source().sourceId());
            assertEquals(122, media.debris().source().sourceId());
            assertEquals(151, media.dry().cueId());
            assertEquals(42, media.release().cueId());
            assertEquals(132, media.blast().cueId());
            assertEquals(17_416, media.dry().pcm().length);
            assertEquals(5_264, media.release().pcm().length);
            assertEquals(26_936, media.blast().pcm().length);
            assertEquals("c2c2face31d3af6c105ad0d6af092d8b21894404e902426f8a60b07634133379",
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(media.activeIcon().pixels())));
            assertSame(media.icons().get(3), media.activeIcon());
            assertNotEquals(media.icons().get(0), media.icons().get(2));
            DoomProjectionTest.checkRetailFit(media);
            verifySourceRows(image, pal);
            DoomCommerceEvidence.checkInstalledShowcase(image);
        } catch (Exception failure) {
            fail("Verified Glove of Doom fixture rejected (" + failure.getClass().getSimpleName()
                    + " at " + failure.getStackTrace()[0] + ")");
        }
    }

    private static void verifySourceRows(Rac1DiscImage image, boolean pal) throws Exception {
        byte[] boot = image.readFile(pal ? "SCES_509.16" : "SCUS_971.99", 8 * 1024 * 1024);
        var price = view(Rac1HudImporter.elfRange(boot, (pal ? 0x1e02b0 : 0x1dffb0) + 20 * 0x18, 0x18));
        assertArrayEquals(new int[]{7500, 5000, 40, 100, 1, 10, 3}, new int[]{
                price.getInt(0), price.getInt(4), price.getShort(8), price.getShort(10),
                price.getShort(12), price.getShort(14), price.getShort(18)});
        assertEquals(20, view(Rac1HudImporter.elfRange(boot, (pal ? 0x1e0098 : 0x1dfd98) + 4 * 4, 4)).getInt());
        var table = Rac1DiscTables.read(image);
        var header = Rac1LevelHeader.read(image, table.levelSector(1));
        long base = header.dataSector() * 2048L;
        var code = view(image.readBytes(base, 8));
        assertTrue(code.getInt(0) >= 0);
        assertTrue(code.getInt(4) > 0 && code.getInt(4) < 4 * 1024 * 1024);
        byte[] overlay = image.readBytes(base + code.getInt(0), code.getInt(4));
        if (WadDecoder.isWad(overlay)) overlay = WadDecoder.decode(overlay, -1);
        var item = view(Rac1HudImporter.overlayRange(overlay, (pal ? 0x179fc0 : 0x179f40) + 20 * 0x4c, 0x4c));
        assertEquals(229, item.getInt(16));
        assertEquals(60020, Short.toUnsignedInt(item.getShort(0x38)));
        assertEquals(223, Short.toUnsignedInt(item.getShort(0x3a)));
        assertEquals(223, view(Rac1HudImporter.overlayRange(overlay, 0x1c9480 + (pal ? 0x280 : 0)
                + 20 * 0x40 + 0x20, 4)).getInt());
        // Check the three dispatched entry points against the retail overlay ranges.
        for (int address : pal ? new int[]{0x2de948, 0x2df958, 0x2d6e40}
                : new int[]{0x2dd6c0, 0x2de650, 0x2d5c10}) {
            assertNotEquals(0, view(Rac1HudImporter.overlayRange(overlay, address, 4)).getInt());
        }
    }

    private static Path pointer(Path path, boolean pal) throws Exception {
        if (!pal) {
            var media = Rac1MediaConfig.read(path);
            if (media == null || !media.revision().equals("NTSC-U v1.00")) throw new IllegalStateException();
            return media.path();
        }
        try (var reader = Files.newBufferedReader(path)) {
            String line = reader.readLine();
            if (line == null || line.length() > 4096) throw new IllegalStateException();
            var match = Pattern.compile("(?i)[a-z]:[\\\\/][^\\r\\n]*?\\.iso\\b").matcher(line);
            if (!match.find()) throw new IllegalStateException();
            Path selected = Path.of(match.group());
            if (match.find()) throw new IllegalStateException();
            return selected;
        }
    }

    private static ByteBuffer view(byte[] bytes) { return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN); }
}
