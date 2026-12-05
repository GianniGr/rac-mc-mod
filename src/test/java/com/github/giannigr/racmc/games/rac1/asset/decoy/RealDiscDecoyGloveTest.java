package com.github.giannigr.racmc.games.rac1.asset.decoy;

import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudImporter;
import com.github.giannigr.racmc.presentation.client.decoy.DecoyGloveViewTest;
import com.github.giannigr.racmc.presentation.client.shop.DecoyCatalogEvidence;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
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
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class RealDiscDecoyGloveTest {
    @Test void ntsc() { check("RACMC_DECOY_NTSC_PROPERTIES", false); }
    @Test void pal() { check("RACMC_DECOY_PAL_POINTER", true); }

    private static void check(String variable, boolean pal) {
        String selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank(), "Private decoy disc pointer not supplied");
        try (var checked = new Rac1DiscValidator().inspect(readPointer(Path.of(selection), pal))) {
            assertTrue(checked.isSupported());
            assertEquals(pal ? Rac1DiscRevision.PAL_V2_00 : Rac1DiscRevision.NTSC_U_V1_00,
                    checked.image().revision());
            var image = checked.image();
            var elf = image.readFile(pal ? "SCES_509.16" : "SCUS_971.99", 8 * 1024 * 1024);
            var price = view(Rac1HudImporter.elfRange(elf, (pal ? 0x1e02b0 : 0x1dffb0) + 25 * 0x18, 0x18));
            var stock = view(Rac1HudImporter.elfRange(elf, pal ? 0x1e0098 : 0x1dfd98, 18 * 4));
            var table = Rac1DiscTables.read(image);
            long base = Rac1LevelHeader.read(image, table.levelSector(1)).dataSector() * 2048L;
            var container = view(image.readBytes(base, 8));
            assertTrue(container.getInt(4) > 0 && container.getInt(4) <= 4 * 1024 * 1024);
            byte[] overlay = image.readBytes(base + container.getInt(0), container.getInt(4));
            if (WadDecoder.isWad(overlay)) overlay = WadDecoder.decode(overlay, -1);
            var item = view(Rac1HudImporter.overlayRange(overlay, (pal ? 0x179fc0 : 0x179f40) + 25 * 0x4c, 0x4c));
            assertEquals(562, item.getInt(0x10));
            assertEquals(DecoyGloveArt.AMMO_CLASS, Short.toUnsignedInt(item.getShort(0x3a)));
            assertEquals(DecoyGloveArt.ICON, Short.toUnsignedInt(item.getShort(0x38)));
            assertEquals(7500, price.getInt(0));
            assertEquals(5000, price.getInt(4));
            assertEquals(10, price.getShort(8));
            assertEquals(50, price.getShort(10));
            assertEquals(2, price.getShort(12));
            assertEquals(20, price.getShort(14));
            assertEquals(10, price.getShort(18));
            assertEquals(25, stock.getInt(11 * 4));
            var profile = Rac1DiscCatalog.supported().profiles().stream()
                    .filter(row -> row.revision() == image.revision()).findFirst().orElseThrow();
            var media = DecoyGloveArt.readVerified(image, profile.imageSha1());
            assertEquals(17, media.glove().skeleton().jointCount());
            assertArrayEquals(new int[]{0, 1, 2}, media.glove().attachmentChain(0));
            assertEquals(1, media.glove().animations()[1].keyCount());
            assertEquals(14, media.decoy().animations()[1].keyCount());
            assertEquals(25, media.decoy().animations()[2].keyCount());
            assertEquals(1, media.puffSlot());
            assertEquals(181, media.dry().cueId());
            assertEquals(42, media.release().cueId());
            assertEquals(142, media.bounceOrHit().cueId());
            assertEquals(100, media.burst().pitchBendPercent());
            assertTrue(media.burst().pcm().length > 16000);
            for (int index = 0; index < media.icons().size(); index++) {
                byte[] pixels = media.icons().get(index).pixels();
                int clear = 0;
                for (int i = 0; i < pixels.length; i += 4) if (pixels[i] == 0) clear++;
                if (index == DecoyGloveArt.ACTIVE_ICON) assertTrue(clear > 100 && clear < 800);
                else assertTrue(clear <= 5, "Framed shop tile should be essentially opaque");
            }
            DecoyGloveViewTest.verify(media);
            DecoyCatalogEvidence.verify(image, profile);
        } catch (Exception failure) {
            fail("Decoy fixture rejected (" + failure.getClass().getSimpleName() + " at "
                    + failure.getStackTrace()[0] + ")");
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
}
