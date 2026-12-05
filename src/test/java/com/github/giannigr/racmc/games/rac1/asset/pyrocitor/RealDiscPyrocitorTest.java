package com.github.giannigr.racmc.games.rac1.asset.pyrocitor;

import com.github.giannigr.racmc.games.rac1.asset.MobyClassReader;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AttachmentSampler;
import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudImporter;
import com.github.giannigr.racmc.presentation.client.sound.Rac1PcmStream;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscImage;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/** Opt-in whole-image validation and read-only source checks. No extracted bytes are retained. */
@EnabledIfEnvironmentVariable(named = "RACMC_P66_IMAGE", matches = ".+")
class RealDiscPyrocitorTest {
    @Test void importsBasePyrocitorAndChecksTheOriginalRecords() throws Exception {
        var validator = new Rac1DiscValidator();
        try (var checked = validator.inspect(Path.of(System.getenv("RACMC_P66_IMAGE")))) {
            assertTrue(checked.isSupported(), "Expected an exact verified retail revision");
            var image = checked.image();
            boolean pal = image.revision() == Rac1DiscRevision.PAL_V2_00;
            assertEquals(System.getenv("RACMC_P66_REVISION"), image.revision().name());
            var profile = validator.catalog().profiles().stream()
                    .filter(candidate -> candidate.revision() == image.revision()).findFirst().orElseThrow();
            var assets = PyrocitorMedia.load(image, profile.imageSha1());
            assertEquals(176, assets.weapon().classNumber());
            assertEquals(214, assets.ammo().source().sourceId());
            assertEquals(179, assets.pilot().source().sourceId());
            assertEquals(List.of(12, 13, 14, 15, 16, 17, 18, 19),
                    assets.flame().stream().map(PyrocitorMedia.Sprite::id).toList());
            assertTrue(assets.flame().stream()
                    .allMatch(frame -> frame.texture().width() == 32 && frame.texture().height() == 32));
            assertEquals(List.of(20, 21, 22, 23, 24, 25, 26, 27),
                    assets.goldFlame().stream().map(PyrocitorMedia.Sprite::id).toList());
            assertNotNull(assets.spark());
            assertEquals(33, assets.spark().id());
            assertEquals(32, assets.glow().id());
            assertEquals(32, assets.glow().texture().width());
            var nozzle = Rac1AttachmentSampler.sample(assets.weapon(), "sequence_1", 0, 0).orElseThrow();
            assertArrayEquals(new float[]{.19602f, .00001f, 1.12005f}, Arrays.copyOfRange(nozzle, 12, 15),
                    .0001f);
            assertSourceRecords(image, pal);
            assertEquipKeys(image);
            assertSourceAudio(assets);
        }
    }

    private static void assertSourceRecords(Rac1DiscImage image, boolean pal) throws Exception {
        var tables = Rac1DiscTables.read(image);
        var header = Rac1LevelHeader.read(image, tables.levelSector(1));
        long base = Rac1LevelData.read(image, header).base();
        var container = view(image.readBytes(base, Rac1LevelData.HEADER_SIZE));
        assertTrue(container.getInt(4) > 0 && container.getInt(4) <= 4 * 1024 * 1024);
        byte[] overlay = image.readBytes(base + container.getInt(0), container.getInt(4));
        if (WadDecoder.isWad(overlay)) overlay = WadDecoder.decode(overlay, -1);
        int delta = pal ? 0x280 : 0;
        var item = row(overlay, (pal ? 0x179fc0 : 0x179f40) + 16 * 0x4c, 0x4c);
        assertEquals(176, item.getInt(0x10));
        assertEquals(2, item.getInt(0x18));
        assertEquals(51, item.getInt(0x24));
        assertEquals(-1, item.getInt(0x28));
        assertEquals(-1, item.getInt(0x2c));
        assertEquals(60016, Short.toUnsignedInt(item.getShort(0x38)));
        assertEquals(214, item.getShort(0x3a));

        var monitor = row(overlay, 0x1c8d90 + delta + 16 * 0x30, 0x30);
        vector(monitor, 0, 0, -1.57f, -3);
        vector(monitor, 0x10, -3.4f, -2.15f, -.15f, .12f);
        var ammo = row(overlay, 0x1c9480 + delta + 16 * 0x40, 0x40);
        vector(ammo, 0, 0, 0);
        vector(ammo, 0x10, 0, 0, -.2f);
        assertEquals(214, ammo.getInt(0x20));
        var weapon = row(overlay, 0x1c9db0 + delta + 16 * 0x30, 0x30);
        vector(weapon, 0, 0, .4f, 0);
        vector(weapon, 0x10, 0, -(float) Math.PI / 2);
        vector(weapon, 0x20, -.3f, 0, .05f);

        var toc = view(tables.bytes());
        int count = toc.getInt(0x14fc);
        assertTrue(count > 0 && count <= 32);
        var hud = view(image.readSectors(toc.getInt(0x14f8), count));
        int record = hud.getInt(4);
        while (record < hud.getInt(8) && Short.toUnsignedInt(hud.getShort(record)) != 60016) record += 8;
        assertTrue(record < hud.getInt(8));
        assertEquals(5, hud.getShort(record + 2));
        assertEquals(57, hud.getShort(record + 4));
        for (int i = 0; i < 5; i++) {
            int imageRef = Short.toUnsignedInt(hud.getShort(hud.getInt(8) + (57 + i) * 4 + 2));
            int page = hud.getInt(0x10) + imageRef * 8;
            assertEquals(5, hud.get(page + 6));
            assertEquals(5, hud.get(page + 7));
        }

        byte[] boot = image.readFile(pal ? "SCES_509.16" : "SCUS_971.99", 8 * 1024 * 1024);
        var stock = view(Rac1HudImporter.elfRange(boot, (pal ? 0x1e0098 : 0x1dfd98) + 4, 4));
        assertEquals(16, stock.getInt());
        var economy = view(Rac1HudImporter.elfRange(boot, (pal ? 0x1e02b0 : 0x1dffb0) + 16 * 0x18, 0x18));
        assertEquals(2500, economy.getInt(0));
        assertEquals(1250, economy.getInt(4));
        assertEquals(1, economy.getShort(0x08));
        assertEquals(5, economy.getShort(0x0a));
        assertEquals(20, economy.getShort(0x0c));
        assertEquals(240, economy.getShort(0x0e));
        assertEquals(120, economy.getShort(0x12));
    }

    private static void assertEquipKeys(Rac1DiscImage image) throws Exception {
        byte[] blob = Rac1LevelAssets.load(image, 1).gadgetClass(176);
        int sequence = MobyClassReader.of(blob).sequenceOffset(0);
        var model = view(blob);
        assertEquals(3, model.get(sequence + 0x12));
        int first = sequence + 0x1c + Byte.toUnsignedInt(model.get(sequence + 0x10)) * 4;
        assertEquals(8 << 16 | 2, model.getInt(first));
        assertEquals(208 << 16 | 3, model.getInt(first + 4));
        assertEquals(224 << 16 | 3, model.getInt(first + 8));
    }

    private static void assertSourceAudio(PyrocitorMedia assets) throws Exception {
        assertEquals(List.of(116, 117, 118, 119), assets.clips().stream().map(clip -> clip.cueId()).toList());
        assertEquals(List.of(
                "e60db85fb932a087babe18890756816235cfed1cfc3e30ad4f9d8ec43f677429",
                "4d074795d8b2b2a4c3a78cf20db1df5882f0917938839129db36f0d49fc68f1a",
                "ed03293c929a06c0a940b1a26f7dee04484dc928eea4739c6b9b2ed69ebcc61f",
                "bfc6fe3b378a1d50f523d1b7615124028e7272e92631b202a41a3e9d64931655"),
                assets.clips().stream().map(clip -> clip.adpcmHash()).toList());
        var loop = assets.clips().get(1);
        byte[] pcm = loop.pcm();
        assertTrue(loop.repeat());
        assertEquals(6692, loop.loopStart());
        assertEquals(25928, loop.loopEnd());
        try (var stream = new Rac1PcmStream(pcm, loop.rate(), loop.loopStart(), loop.loopEnd())) {
            byte[] firstRead = new byte[pcm.length + 20];
            stream.read(firstRead.length).get(firstRead);
            assertTrue(Arrays.equals(pcm, 0, pcm.length, firstRead, 0, pcm.length),
                    "The first stream read plays the intro and full original body");
            assertTrue(Arrays.equals(pcm, 2 * loop.loopStart(), 2 * loop.loopStart() + 20,
                    firstRead, pcm.length, firstRead.length), "The loop resumes at the original start sample");
        }
    }

    private static ByteBuffer row(byte[] overlay, int address, int size) throws Exception {
        return view(Rac1HudImporter.overlayRange(overlay, address, size));
    }

    private static ByteBuffer view(byte[] bytes) {
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static void vector(ByteBuffer bytes, int offset, float... values) {
        for (int i = 0; i < values.length; i++) assertEquals(values[i], bytes.getFloat(offset + i * 4), .00001f);
    }
}
