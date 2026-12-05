package com.github.giannigr.racmc.games.rac1.asset.morph;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.MobyClassReader;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AttachmentSampler;
import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudImporter;
import com.github.giannigr.racmc.presentation.client.morph.MorphORayViewTest;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class RealDiscMorphORayTest {
    @Test void ntsc() { check("RACMC_P85_NTSC", Rac1DiscRevision.NTSC_U_V1_00); }
    @Test void pal() { check("RACMC_P85_PAL", Rac1DiscRevision.PAL_V2_00); }

    private static void check(String variable, Rac1DiscRevision revision) {
        String selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank(), "Private Morph-o-Ray fixture not supplied");
        try (var checked = new Rac1DiscValidator().inspect(Path.of(selection))) {
            assertTrue(checked.isSupported());
            assertEquals(revision, checked.image().revision());
            var profile = Rac1DiscCatalog.supported().profiles().stream()
                    .filter(p -> p.revision() == revision).findFirst().orElseThrow();
            var image = checked.image();
            var media = MorphORayMedia.readVerified(image, profile.imageSha1());
            assertEquals(185, media.held().classNumber());
            assertEquals(270, media.chicken().classNumber());
            assertEquals(8, media.effects().size());
            assertTrue(media.loop().repeat());
            assertFalse(media.conversion().repeat());
            assertEquals(128, media.loop().cueId());
            assertEquals(11844, media.loop().loopEnd() - media.loop().loopStart());
            assertEquals(154, media.conversion().cueId());
            assertEquals(List.of(129, 130, 131), media.draw().stream().map(cue -> cue.cueId()).toList());
            MorphORayViewTest.verifyRetailFit(media.held());
            var held = media.held();
            int[] chain = held.attachmentChain(0);
            var idle = Rac1AnimationEvaluator.evaluateChain(held.skeleton(), held.animations()[Math.min(1, held.animations().length - 1)], 0);
            int at = (chain.length > 0 ? chain[chain.length - 1] : 0) * 16;
            System.out.printf("%s meshes=%d/%d seq=%d/%d chain=%s emitter=%s emblem=%s fx=%s audio=%d:%d:%d/%d%n",
                    revision, held.mesh().triangleCount(), media.chicken().mesh().triangleCount(),
                    held.animations().length, media.chicken().animations().length,
                    Arrays.toString(chain), Arrays.toString(Arrays.copyOfRange(idle, at + 12, at + 15)),
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(media.emblem().pixels())),
                    media.effects().stream().map(t -> t.ref().sourceId()).toList(), media.loop().cueId(),
                    media.loop().loopStart(), media.loop().loopEnd(), media.conversion().cueId());
            var level = Rac1LevelAssets.load(image, 14);
            assertNotNull(level.coreIndex().mobyClass(1354), "Oltanis world pickup class");
            var tables = Rac1DiscTables.read(image);
            long base = Rac1LevelHeader.read(image, tables.levelSector(1)).dataSector() * 2048;
            var span = view(image.readBytes(base, 8));
            int size = span.getInt(4);
            assertTrue(size > 0 && size <= 4 * 1024 * 1024);
            var overlay = image.readBytes(base + span.getInt(0), size);
            if (WadDecoder.isWad(overlay)) overlay = WadDecoder.decode(overlay, -1);
            boolean pal = revision == Rac1DiscRevision.PAL_V2_00;
            var row = view(Rac1HudImporter.overlayRange(overlay, (pal ? 0x179fc0 : 0x179f40) + 21 * 0x4c, 0x4c));
            assertEquals(1, row.get(0x18));
            assertEquals(60021, Short.toUnsignedInt(row.getShort(0x38)));
            assertEquals(185, row.getInt(0x10));
            assertEquals(-1, row.getShort(0x3a));
            assertEquals(56, row.getInt(0x24));
            assertEquals(57, row.getInt(0x28));
            assertEquals(62, row.getInt(0x2c));
            var elf = image.readFile(pal ? "SCES_509.16" : "SCUS_971.99", 8 * 1024 * 1024);
            var economy = view(Rac1HudImporter.elfRange(elf, (pal ? 0x1e02b0 : 0x1dffb0) + 21 * 0x18, 0x18));
            assertEquals(0, economy.getInt(0));
            assertEquals(0, economy.getInt(4));
            for (int field : new int[]{8, 10, 12, 14, 18}) assertEquals(0, economy.getShort(field));
            var stock = view(Rac1HudImporter.elfRange(elf, pal ? 0x1e0098 : 0x1dfd98, 19 * 4));
            for (int i = 0; i < 19; i++) assertNotEquals(21, stock.getInt(i * 4));

            var cityHeader = view(image.readSectors(tables.levelSector(14), 5));
            int range = pal ? 0x18 : 0x10;
            int sector = cityHeader.getInt(range), sectors = cityHeader.getInt(range + 4);
            assertTrue(sector > 0 && sectors > 0 && sectors <= 2048);
            var gameplay = view(WadDecoder.decode(image.readSectors(sector, sectors), -1));
            int instances = gameplay.getInt(0x44), count = gameplay.getInt(instances);
            assertTrue(count > 0 && count <= 16384 && instances + 16L + count * 0x78L <= gameplay.capacity());
            int pickups = 0;
            for (int i = 0; i < count; i++) {
                int entry = instances + 16 + i * 0x78;
                assertEquals(0x78, gameplay.getInt(entry));
                if (gameplay.getInt(entry + 0x18) == 1354) pickups++;
            }
            assertEquals(1, pickups);

            var novalis = Rac1LevelAssets.load(image, 1);
            var ratchet = Rac1AssetExtractor.readAnimatedAsset(novalis, 0);
            for (int stance : new int[]{56, 57, 62}) {
                var grip = Rac1AttachmentSampler.sample(ratchet, "ratchet_sequence_" + stance, 0, 0).orElseThrow();
                assertTrue(grip[1] > .99 && grip[8] > .99, "Local +X is upright and +Z aims forward");
            }
            byte[] gadget = novalis.gadgetClass(185);
            int draw = MobyClassReader.of(gadget).sequenceOffset(0);
            var records = view(gadget);
            assertEquals(3, Byte.toUnsignedInt(records.get(draw + 0x12)));
            int first = draw + 0x1c + Byte.toUnsignedInt(records.get(draw + 0x10)) * 4;
            assertEquals(8 << 16 | 1, records.getInt(first));
            assertEquals(34 << 16 | 2, records.getInt(first + 4));
            assertEquals(64 << 16 | 3, records.getInt(first + 8));
        } catch (Exception failure) {
            fail("Verified Morph-o-Ray fixture rejected (" + failure.getClass().getSimpleName()
                    + " at " + failure.getStackTrace()[0] + ")");
        }
    }

    private static ByteBuffer view(byte[] bytes) {
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }
}
