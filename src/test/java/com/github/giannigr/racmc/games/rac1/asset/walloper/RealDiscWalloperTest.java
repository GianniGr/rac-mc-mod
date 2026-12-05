package com.github.giannigr.racmc.games.rac1.asset.walloper;

import com.github.giannigr.racmc.games.rac1.asset.MobyClassReader;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudImporter;
import com.github.giannigr.racmc.presentation.client.walloper.WalloperViewTest;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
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
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class RealDiscWalloperTest {
    @Test void ntsc() { check("RACMC_P83_NTSC_PROPERTIES", false); }
    @Test void pal() { check("RACMC_P83_PAL_POINTER", true); }

    private static void check(String variable, boolean pal) {
        String pointer = System.getenv(variable);
        assumeTrue(pointer != null && !pointer.isBlank(), "Private Walloper disc pointer not supplied");
        var revision = pal ? Rac1DiscRevision.PAL_V2_00 : Rac1DiscRevision.NTSC_U_V1_00;
        try (var checked = new Rac1DiscValidator().inspect(readPointer(Path.of(pointer), pal))) {
            assertTrue(checked.isSupported());
            var image = checked.image();
            assertEquals(revision, image.revision());
            var profile = Rac1DiscCatalog.supported().profiles().stream()
                    .filter(p -> p.revision() == revision).findFirst().orElseThrow();
            var elf = image.readFile(pal ? "SCES_509.16" : "SCUS_971.99", 8 * 1024 * 1024);
            var price = view(Rac1HudImporter.elfRange(elf, (pal ? 0x1e02b0 : 0x1dffb0) + 18 * 0x18, 0x18));
            assertEquals(WalloperArt.WEAPON_PRICE, price.getInt(0));
            assertEquals(WalloperArt.PERSUADER_PRICE, price.getInt(4));
            for (int field : new int[]{8, 10, 12, 14, 18}) assertEquals(0, price.getShort(field));
            var stock = view(Rac1HudImporter.elfRange(elf, pal ? 0x1e0098 : 0x1dfd98, 26 * 4));
            assertEquals(WalloperArt.RETAIL_STOCK_LEVEL, firstStockRow(stock));
            var tables = Rac1DiscTables.read(image);
            long base = Rac1LevelHeader.read(image, tables.levelSector(1)).dataSector() * 2048L;
            var container = view(image.readBytes(base, 8));
            int size = container.getInt(4);
            assertTrue(size > 0 && size <= 4 * 1024 * 1024);
            byte[] overlay = image.readBytes(base + container.getInt(0), size);
            if (WadDecoder.isWad(overlay)) overlay = WadDecoder.decode(overlay, -1);
            var item = view(Rac1HudImporter.overlayRange(overlay, (pal ? 0x179fc0 : 0x179f40) + 18 * 0x4c, 0x4c));
            assertEquals(WalloperArt.ICON, Short.toUnsignedInt(item.getShort(0x38)));
            assertEquals(WalloperArt.HELD_CLASS, item.getInt(0x10));
            assertEquals(-1, item.getShort(0x3a));
            assertEquals(0, item.getInt(0x18));
            var media = WalloperArt.readVerified(image, profile.imageSha1());
            var level = Rac1LevelAssets.load(image, 1);
            byte[] gadget = level.gadgetClass(180);
            var model = view(gadget);
            assertEquals(3, Byte.toUnsignedInt(gadget[13]));
            var reader = MobyClassReader.of(gadget);
            for (int i = 0; i < 4; i++) {
                int seq = reader.sequenceOffset(i);
                assertEquals(i == 0 ? 1 : 0, Byte.toUnsignedInt(model.get(seq + 0x12)));
                if (i == 0) {
                    int cue = seq + 0x1c + Byte.toUnsignedInt(model.get(seq + 0x10)) * 4;
                    assertEquals(8 << 16 | 2, model.getInt(cue));
                }
            }
            int delta = pal ? 0x280 : 0;
            assertArrayEquals(new float[]{0, 0, 0, 0, -1, -.2f, -.1f, .09f},
                    floats(overlay, 0x1c8d90 + delta + 18 * 0x30, 8));
            assertArrayEquals(new float[]{0, .1f, 0, 0, 3, 1.57f, 0, 0, 1, -.05f, .2f, 0},
                    floats(overlay, 0x1c9db0 + delta + 18 * 0x30, 12));
            assertEquals(789, media.held().mesh().vertexCount());
            assertSame(media.offerIcon(), media.itemIcon());
            assertEquals("de25ae115b966835ccfe969e2508bfb380c3537bd925a2719d03abccdfe76afb",
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(media.itemIcon().pixels())));
            assertEquals(List.of(125, 126, 127), media.sounds().stream().map(clip -> clip.cueId()).toList());
            for (var clip : media.sounds()) {
                assertFalse(clip.repeat());
                assertTrue(clip.pcm().length > 0);
            }
            for (var texture : List.of(media.core(), media.glow(), media.fist(), media.sparkle())) {
                assertTrue(visible(texture), "Original effect texture missing visible pixels");
            }
            WalloperViewTest.verifyRetailFit(media.held());
        } catch (Exception failure) {
            fail("Verified Walloper fixture rejected (" + failure.getClass().getSimpleName()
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
            var match = Pattern.compile("(?i)[a-z]:[\\\\/][^\\r\\n]*?\\.iso\\b").matcher(first);
            if (!match.find()) throw new IllegalStateException();
            Path selected = Path.of(match.group());
            if (match.find()) throw new IllegalStateException();
            return selected;
        }
    }

    private static ByteBuffer view(byte[] bytes) {
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static int firstStockRow(ByteBuffer stock) {
        for (int i = 0; i < stock.capacity() / 4; i++) if (stock.getInt(i * 4) == WalloperArt.ITEM) return i;
        return -1;
    }

    private static float[] floats(byte[] overlay, int address, int count) throws Exception {
        var values = new float[count];
        view(Rac1HudImporter.overlayRange(overlay, address, count * 4)).asFloatBuffer().get(values);
        return values;
    }

    private static boolean visible(Rac1Texture texture) {
        var pixels = texture.pixels();
        for (int i = 0; i < pixels.length; i += 4) if (pixels[i] != 0) return true;
        return false;
    }
}
