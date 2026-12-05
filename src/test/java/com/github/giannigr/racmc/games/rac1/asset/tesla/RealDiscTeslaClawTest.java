package com.github.giannigr.racmc.games.rac1.asset.tesla;

import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudImporter;
import com.github.giannigr.racmc.presentation.client.tesla.TeslaClawViewTest;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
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

/** Opt-in via private pointer paths; never emits the pointers, local paths, or media bytes. */
class RealDiscTeslaClawTest {
    private static final Pattern ISO_PATH = Pattern.compile("(?i)[a-z]:[\\\\/][^\\r\\n]*?\\.iso\\b");

    @Test void ntscClaw() {
        check("RACMC_TESLA_NTSC_PROPERTIES", Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test void palClaw() {
        check("RACMC_TESLA_PAL_POINTER", Rac1DiscRevision.PAL_V2_00);
    }

    private static void check(String variable, Rac1DiscRevision expected) {
        String selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank(), "Private Tesla disc pointer not supplied");
        boolean pal = expected == Rac1DiscRevision.PAL_V2_00;
        try {
            Path pointer = Path.of(selection);
            try (var checked = new Rac1DiscValidator().inspect(readPointer(pointer, pal))) {
                assertTrue(checked.isSupported());
                assertEquals(expected, checked.image().revision());
                var profile = Rac1DiscCatalog.supported().profiles().stream()
                        .filter(current -> current.revision() == expected).findFirst().orElseThrow();
                var media = TeslaClawArt.readVerified(checked.image(), profile.imageSha1());
                checkIcon(checked.image(), pal, media);
                TeslaClawViewTest.checkRetailFit(media.held());
                assertEquals(177, media.held().classNumber());
                assertEquals(213, media.ammo().classNumber());
                assertEquals(5, media.icons().size());
                assertEquals(13, media.held().skeleton().jointCount());
                var draw = media.held().animations()[0].sourceTiming();
                assertEquals(10, draw.headerTimes16().length);
                assertEquals(.1f, draw.sourceSeconds()[1], .0001f);
                assertEquals(.9f, draw.sourceSeconds()[9], .0001f);
                for (var texture : java.util.List.of(media.core(), media.glow(), media.claw())) {
                    boolean visible = false;
                    byte[] pixels = texture.pixels();
                    for (int i = 0; i < pixels.length; i += 4) visible |= pixels[i] != 0;
                    assertTrue(visible, "Verified Tesla FX texture is visibly nonempty");
                }
                for (int slot = 0; slot < 5; slot++) {
                    var clip = media.sounds().get(slot);
                    assertEquals(120 + slot, clip.cueId());
                    assertEquals(slot == 4, clip.repeat());
                    assertEquals(slot == 4 ? 28 : -1, clip.loopStart());
                }
                assertEquals(16_548, media.sounds().get(4).loopEnd());
                var elf = checked.image().readFile(pal ? "SCES_509.16" : "SCUS_971.99", 8 * 1024 * 1024);
                var price = view(Rac1HudImporter.elfRange(elf, (pal ? 0x1e02b0 : 0x1dffb0) + 19 * 0x18, 0x18));
                assertEquals(40_000, price.getInt(0));
                assertEquals(30_000, price.getInt(4));
                assertEquals(1, price.getShort(8));
                assertEquals(10, price.getShort(10));
                assertEquals(20, price.getShort(12));
                assertEquals(240, price.getShort(14));
                assertEquals(120, price.getShort(18));
                var stock = view(Rac1HudImporter.elfRange(elf, (pal ? 0x1e0098 : 0x1dfd98) + 14 * 4, 4));
                assertEquals(19, stock.getInt());
            }
        } catch (Exception failure) {
            fail("Verified Tesla fixture rejected (" + failure.getClass().getSimpleName()
                    + " at " + failure.getStackTrace()[0] + ")");
        }
    }

    private static Path readPointer(Path path, boolean pal) throws Exception {
        if (!pal) {
            var config = Rac1MediaConfig.read(path);
            if (config == null || !config.revision().equals("NTSC-U v1.00")) throw new IllegalStateException();
            return config.path();
        }
        try (var reader = Files.newBufferedReader(path)) {
            String first = reader.readLine();
            if (first == null || first.length() > 4096) throw new IllegalStateException();
            var match = ISO_PATH.matcher(first);
            if (!match.find()) throw new IllegalStateException();
            Path selected = Path.of(match.group());
            if (match.find()) throw new IllegalStateException();
            return selected;
        }
    }

    private static ByteBuffer view(byte[] bytes) {
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static void checkIcon(Rac1DiscImage image, boolean pal, TeslaClawArt.Media media) throws Exception {
        var table = Rac1DiscTables.read(image);
        long base = Rac1LevelHeader.read(image, table.levelSector(1)).dataSector() * 2048L;
        var container = view(image.readBytes(base, 8));
        int size = container.getInt(4);
        assertTrue(size > 0 && size <= 4 * 1024 * 1024);
        byte[] overlay = image.readBytes(base + container.getInt(0), size);
        if (WadDecoder.isWad(overlay)) overlay = WadDecoder.decode(overlay, -1);
        var item = view(Rac1HudImporter.overlayRange(overlay, (pal ? 0x179fc0 : 0x179f40) + 19 * 0x4c, 0x4c));
        assertEquals(TeslaClawArt.ICON, Short.toUnsignedInt(item.getShort(0x38)));
        assertEquals(TeslaClawArt.HELD_CLASS, item.getInt(0x10));
        assertEquals(TeslaClawArt.AMMO_CLASS, item.getShort(0x3a));

        var icon = media.activeWeaponIcon();
        assertSame(media.icons().get(3), icon);
        assertEquals("0b253aa3bff05e263aa3d0580235f9b60947b0181087bdad3b5c0edc7ab1b414",
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(icon.pixels())));
        for (int i = 0; i < media.icons().size(); i++) {
            int transparent = 0, fractional = 0;
            byte[] pixels = media.icons().get(i).pixels();
            for (int offset = 0; offset < pixels.length; offset += 4) {
                int alpha = Byte.toUnsignedInt(pixels[offset]);
                if (alpha == 0) transparent++;
                else if (alpha != 255) fractional++;
            }
            assertEquals(i == 3 ? 375 : 0, transparent);
            assertEquals(i == 3 ? 100 : 0, fractional);
        }
        var toc = view(table.bytes());
        var hud = view(image.readSectors(toc.getInt(0x14f8), toc.getInt(0x14fc)));
        int frames = hud.getInt(8);
        int first = -1;
        for (int at = hud.getInt(4); at < frames; at += 8) {
            if (Short.toUnsignedInt(hud.getShort(at)) != TeslaClawArt.ICON) continue;
            first = Short.toUnsignedInt(hud.getShort(at + 4));
            break;
        }
        assertEquals(73, first);
        int[] pages = {38, 121, 39, 40, 122};
        for (int i = 0; i < pages.length; i++) {
            int row = frames + (first + i) * 4;
            assertEquals(5 + i, Short.toUnsignedInt(hud.getShort(row)));
            assertEquals(pages[i], Short.toUnsignedInt(hud.getShort(row + 2)));
        }
    }
}
