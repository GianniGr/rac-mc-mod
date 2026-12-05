package com.github.giannigr.racmc.games.rac1.asset.mine;

import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudImporter;
import com.github.giannigr.racmc.presentation.client.mine.MineGloveProjectionTest;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaConfig;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveStock;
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

/** Fully admits both revisions from private pointers without logging or copying either image. */
public final class RealDiscMineGloveTest {
    private static final Pattern ISO_PATH = Pattern.compile("(?i)[a-z]:[\\\\/][^\\r\\n]*?\\.iso\\b");
    private static final String EMBLEM = "1612c822c4c0f0bfb43b1425b5072fba292b5893546e3e5e7b3be2c1076479b3";

    @Test void ntsc() { check(false); }
    @Test void pal() { check(true); }

    private static void check(boolean pal) {
        var revision = pal ? Rac1DiscRevision.PAL_V2_00 : Rac1DiscRevision.NTSC_U_V1_00;
        try (var checked = new Rac1DiscValidator().inspect(readPointer(pal))) {
            assertTrue(checked.isSupported());
            var image = checked.image();
            assertEquals(revision, image.revision());
            var profile = Rac1DiscCatalog.supported().profiles().stream().filter(p -> p.revision() == revision)
                    .findFirst().orElseThrow();
            var table = Rac1DiscTables.read(image);
            long base = Rac1LevelHeader.read(image, table.levelSector(1)).dataSector() * 2048L;
            var header = view(image.readBytes(base, 8));
            int size = header.getInt(4);
            assertTrue(size > 0 && size <= 4 * 1024 * 1024);
            var overlay = image.readBytes(base + header.getInt(0), size);
            if (WadDecoder.isWad(overlay)) overlay = WadDecoder.decode(overlay, -1);
            var item = view(Rac1HudImporter.overlayRange(overlay, (pal ? 0x179fc0 : 0x179f40) + 17 * 0x4c, 0x4c));
            assertEquals(6, item.getInt(0xc), "Worn Mine Glove uses Ratchet's forearm attachment");
            assertEquals(190, item.getInt(0x10));
            assertEquals(60017, Short.toUnsignedInt(item.getShort(0x38)));
            assertEquals(225, Short.toUnsignedInt(item.getShort(0x3a)));
            var elf = image.readFile(pal ? "SCES_509.16" : "SCUS_971.99", 8 * 1024 * 1024);
            var price = view(Rac1HudImporter.elfRange(elf, (pal ? 0x1e02b0 : 0x1dffb0) + 17 * 0x18, 0x18));
            assertEquals(MineGloveStock.PRICE, price.getInt(0));
            assertEquals(5000, price.getInt(4));
            assertEquals(MineGloveStock.GADGETRON_REFILL, price.getShort(8));
            assertEquals(MineGloveStock.PDA_REFILL, price.getShort(10));
            assertEquals(MineGloveStock.PICKUP, price.getShort(12));
            assertEquals(MineGloveStock.CAP, price.getShort(14));
            assertEquals(MineGloveStock.FILL, price.getShort(18));
            var stock = view(Rac1HudImporter.elfRange(elf, pal ? 0x1e0098 : 0x1dfd98, 19 * 4));
            assertEquals(17, stock.getInt(5 * 4));
            for (int i = 0; i < 5; i++) assertNotEquals(17, stock.getInt(i * 4));

            var media = MineGloveArt.readVerified(image, profile.imageSha1());
            assertEquals(190, media.glove().classNumber());
            assertEquals(74, media.mine().classNumber());
            assertEquals(225, media.ammo().classNumber());
            assertEquals(2, media.mine().skeleton().jointCount());
            assertEquals(3, media.mine().animations().length);
            var icon = media.activeIcon();
            assertSame(media.icons().get(3), icon);
            assertEquals(EMBLEM, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(icon.pixels())));
            for (int i = 0; i < media.icons().size(); i++) {
                var pixels = media.icons().get(i).pixels();
                int clear = 0, fractional = 0;
                for (int at = 0; at < pixels.length; at += 4) {
                    if (pixels[at] == 0) clear++;
                    else if (pixels[at] != (byte) 255) fractional++;
                }
                assertEquals(i == 3 ? 333 : 0, clear);
                assertEquals(i == 3 ? 109 : 0, fractional);
            }
            assertEquals(137, media.dry().cueId());
            assertEquals(42, media.throwVoice().cueId());
            assertEquals(85, media.seek().cueId());
            assertEquals(86, media.seekLoop().cueId());
            assertTrue(media.seekLoop().repeat());
            assertEquals(28, media.seekLoop().loopStart());
            assertEquals(19404, media.seekLoop().loopEnd());
            assertEquals(87, media.detonate().cueId());
            assertEquals(149, media.pickup().cueId());
            assertEquals(11, media.airPuffFrames().size());
            assertTrue(media.sprites().size() > 8);
            System.out.printf("%s Mine Glove air puff frames %s, spark slot %d%n",
                    revision, media.airPuffFrames(), media.spark());
            for (var sprite : media.sprites()) {
                boolean visible = false;
                byte[] pixels = sprite.texture().pixels();
                for (int i = 0; i < pixels.length; i += 4) visible |= pixels[i] != 0;
                assertTrue(visible, "Original Mine Glove texture is empty");
            }
            MineGloveProjectionTest.verify(media);
        } catch (org.opentest4j.TestAbortedException unconfigured) {
            throw unconfigured;
        } catch (Exception failure) {
            fail("Private Mine Glove fixture failed (" + failure.getClass().getSimpleName()
                    + " at " + failure.getStackTrace()[0] + ")");
        }
    }

    public static Path readPointer(boolean pal) throws Exception {
        String selection = System.getenv(pal ? "RACMC_MINE_PAL_POINTER" : "RACMC_MINE_NTSC_PROPERTIES");
        assumeTrue(selection != null && !selection.isBlank());
        var path = Path.of(selection);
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
            var selected = Path.of(match.group());
            if (match.find()) throw new IllegalStateException();
            return selected;
        }
    }

    private static ByteBuffer view(byte[] bytes) { return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN); }
}
