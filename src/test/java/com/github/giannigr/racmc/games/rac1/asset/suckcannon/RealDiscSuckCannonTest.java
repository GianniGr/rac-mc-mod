package com.github.giannigr.racmc.games.rac1.asset.suckcannon;

import com.github.giannigr.racmc.games.rac1.asset.MobyClassReader;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AttachmentSampler;
import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudImporter;
import com.github.giannigr.racmc.presentation.client.suckcannon.SuckCannonViewTest;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscImage;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaConfig;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;
import java.security.MessageDigest;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class RealDiscSuckCannonTest {
    private static final Pattern PATH = Pattern.compile("(?i)[a-z]:[\\\\/][^\\r\\n]*?\\.iso\\b");

    @Test void ntsc() { check("RACMC_P80_NTSC_POINTER", Rac1DiscRevision.NTSC_U_V1_00); }
    @Test void pal() { check("RACMC_P80_PAL_POINTER", Rac1DiscRevision.PAL_V2_00); }

    private static void check(String variable, Rac1DiscRevision revision) {
        String selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank(), "Private Suck Cannon disc pointer not supplied");
        try {
            try (var checked = new Rac1DiscValidator().inspect(pointer(Path.of(selection), revision))) {
                assertTrue(checked.isSupported());
                assertEquals(revision, checked.image().revision());
                inspect(checked.image(), revision == Rac1DiscRevision.PAL_V2_00);
            }
        } catch (Exception failure) {
            fail("Verified Suck Cannon fixture rejected (" + failure.getClass().getSimpleName()
                    + " at " + failure.getStackTrace()[0] + ")");
        }
    }

    private static Path pointer(Path file, Rac1DiscRevision revision) throws Exception {
        if (revision == Rac1DiscRevision.NTSC_U_V1_00) {
            var config = Rac1MediaConfig.read(file);
            if (config == null || !config.revision().equals("NTSC-U v1.00")) throw new IllegalStateException();
            return config.path();
        }
        try (var reader = Files.newBufferedReader(file)) {
            String first = reader.readLine();
            if (first == null || first.length() > 4096) throw new IllegalStateException();
            var match = PATH.matcher(first);
            if (!match.find()) throw new IllegalStateException();
            Path result = Path.of(match.group());
            if (match.find()) throw new IllegalStateException();
            return result;
        }
    }

    private static ByteBuffer view(byte[] source) {
        return ByteBuffer.wrap(source).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static void inspect(Rac1DiscImage image, boolean pal) throws Exception {
        var index = Rac1DiscTables.read(image);
        var header = Rac1LevelHeader.read(image, index.levelSector(1));
        long base = header.dataSector() * 2048L;
        var range = view(image.readBytes(base, 8));
        int size = range.getInt(4);
        assertTrue(size > 0 && size <= 4 * 1024 * 1024);
        byte[] overlay = image.readBytes(base + range.getInt(0), size);
        if (WadDecoder.isWad(overlay)) overlay = WadDecoder.decode(overlay, -1);
        var item = view(Rac1HudImporter.overlayRange(overlay, (pal ? 0x179fc0 : 0x179f40) + 9 * 0x4c, 0x4c));
        assertEquals(849, item.getInt(0x10));
        assertEquals(60009, Short.toUnsignedInt(item.getShort(0x38)));
        assertEquals(-1, item.getShort(0x3a));
        assertEquals(2, item.getInt(0x18));
        var elf = image.readFile(pal ? "SCES_509.16" : "SCUS_971.99", 8 * 1024 * 1024);
        var price = view(Rac1HudImporter.elfRange(elf, (pal ? 0x1e02b0 : 0x1dffb0) + 9 * 0x18, 0x18));
        assertEquals(0, price.getInt(0));
        assertEquals(0, price.getInt(4));
        for (int i : new int[]{8, 10, 12, 14, 18}) assertEquals(0, price.getShort(i));
        int stock = 0;
        var rows = view(Rac1HudImporter.elfRange(elf, pal ? 0x1e0098 : 0x1dfd98, 19 * 4));
        while (rows.hasRemaining()) if (rows.getInt() == 9) stock++;
        assertEquals(0, stock);
        var eudoraHeader = view(image.readSectors(index.levelSector(4), 1));
        assertEquals(4, eudoraHeader.getInt(0));
        int offset = pal ? 0x18 : 0x10;
        int sectors = eudoraHeader.getInt(offset + 4);
        assertTrue(sectors > 0 && sectors <= 2048);
        var instances = view(WadDecoder.decode(image.readSectors(eudoraHeader.getInt(offset), sectors), -1));
        int table = instances.getInt(0x44), entries = instances.getInt(table);
        assertTrue(entries > 0 && entries <= 8192);
        int pickup = -1;
        for (int i = 0; i < entries; i++) {
            int at = table + 0x10 + i * 0x78;
            assertEquals(0x78, instances.getInt(at));
            if (instances.getInt(at + 0x18) == 1120) {
                assertEquals(-1, pickup);
                pickup = i;
            }
        }
        assertEquals(516, pickup);

        var profile = Rac1DiscCatalog.supported().profiles().stream()
                .filter(p -> p.revision() == image.revision()).findFirst().orElseThrow();
        var media = SuckCannonMedia.load(image, profile.imageSha1());
        var frames = SuckCannonMedia.iconFrames(image, index.bytes());
        assertEquals(5, frames.size());
        assertEquals("bb96c0f930032a7babec00a2f873dbcdd088c5cd00a7bbd6ed32786e6d60698b", hash(media.emblem().pixels()));
        assertEquals("a3a2e7ab936727253a8f5cc6157d7c21e0b76060f7cbebf4a5d02945520680a5", hash(frames.get(3).pixels()));
        assertEquals(64, media.vortex().width());
        assertEquals(64, media.vortex().height());
        assertEquals(0, media.smoke().id());
        assertEquals(0, media.trail().id());
        for (var texture : java.util.List.of(media.vortex(), media.smoke().texture(), media.trail().texture())) {
            long alphaTotal = 0;
            for (int i = 0; i < texture.pixels().length; i += 4) alphaTotal += Byte.toUnsignedInt(texture.pixels()[i]);
            assertTrue(alphaTotal > 0);
        }
        var level = Rac1LevelAssets.load(image, 1);
        var blob = level.gadgetClass(849);
        var reader = MobyClassReader.of(blob);
        var raw = view(blob);
        var held = media.held();
        for (int seq = 0; seq < held.animations().length; seq++) {
            int at = reader.sequenceOffset(seq);
            int framesCount = Byte.toUnsignedInt(raw.get(at + 0x10));
            int triggers = Byte.toUnsignedInt(raw.get(at + 0x12));
            var keys = new int[triggers * 2];
            for (int i = 0; i < keys.length; i++) {
                keys[i] = Short.toUnsignedInt(raw.getShort(at + 0x1c + framesCount * 4 + i * 2));
            }
            assertArrayEquals(seq == 0 ? new int[]{4, 48, 0, 144, 3, 256}
                    : seq == 5 ? new int[]{1, 32} : new int[0], keys);
        }
        assertEquals(1.0 / 30, held.animations()[0].sourceTiming().sourceSeconds()[1], .0001);
        assertEquals(1.0 / 30, held.animations()[5].sourceTiming().sourceSeconds()[1], .0001);
        var mouth = Rac1AttachmentSampler.sample(held, "sequence_1", 0, 0).orElseThrow();
        assertEquals(.8241518, mouth[14], 1e-6);
        int stance = item.getInt(0x24);
        System.out.printf("P80 Eudora class 1120 instance=%d, standing sequence=%d%n", pickup, stance);
        SuckCannonViewTest.retail(held, Rac1AssetExtractor.readAnimatedAsset(level, 0), stance);
    }

    private static String hash(byte[] pixels) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(pixels));
    }
}
