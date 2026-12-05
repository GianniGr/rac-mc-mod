package com.github.giannigr.racmc.games.rac1.asset.visibomb;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AttachmentSampler;
import com.github.giannigr.racmc.games.rac1.asset.MobyClassReader;
import com.github.giannigr.racmc.games.rac1.asset.effect.Rac1EffectBankImporter;
import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudImporter;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "RACMC_P81_IMAGE", matches = ".+")
class RealDiscVisibombTest {
    @Test void importsOriginalProfilesAndChecksRetailEconomy() throws Exception {
        var validator = new Rac1DiscValidator();
        try (var checked = validator.inspect(Path.of(System.getenv("RACMC_P81_IMAGE")))) {
            assertTrue(checked.isSupported(), "A full-image-verified retail revision is required");
            var image = checked.image();
            assertEquals(System.getenv("RACMC_P81_REVISION"), image.revision().name());
            var profile = validator.catalog().profiles().stream()
                    .filter(item -> item.revision() == image.revision()).findFirst().orElseThrow();
            boolean pal = image.revision() == Rac1DiscRevision.PAL_V2_00;
            var media = VisibombMedia.readVerified(image, profile.imageSha1());
            assertEquals(163, media.weapon().classNumber());
            assertEquals(222, media.ammo().classNumber());
            assertEquals(172, media.missile().classNumber());
            assertEquals(179, media.glow().classNumber());
            byte[] boot = image.readFile(pal ? "SCES_509.16" : "SCUS_971.99", 8 * 1024 * 1024);
            var stock = view(Rac1HudImporter.elfRange(boot, pal ? 0x1e0098 : 0x1dfd98, 11 * 4));
            for (int i = 0; i < 10; i++) assertNotEquals(13, stock.getInt(i * 4));
            assertEquals(13, stock.getInt(10 * 4));
            var economy = view(Rac1HudImporter.elfRange(boot, (pal ? 0x1e02b0 : 0x1dffb0) + 13 * 0x18, 24));
            assertEquals(15_000, economy.getInt(0));
            assertEquals(10_000, economy.getInt(4));
            assertEquals(100, economy.getShort(8));
            assertEquals(200, economy.getShort(10));
            assertEquals(1, economy.getShort(12));
            assertEquals(20, economy.getShort(14));
            assertEquals(10, economy.getShort(18));

            var tables = Rac1DiscTables.read(image);
            var header = Rac1LevelHeader.read(image, tables.levelSector(1));
            long base = Rac1LevelData.read(image, header).base();
            var container = view(image.readBytes(base, Rac1LevelData.HEADER_SIZE));
            int size = container.getInt(4);
            assertTrue(size > 0 && size <= 4 * 1024 * 1024);
            byte[] overlay = image.readBytes(base + container.getInt(0), size);
            if (WadDecoder.isWad(overlay)) overlay = WadDecoder.decode(overlay, -1);
            var item = view(Rac1HudImporter.overlayRange(overlay, (pal ? 0x179fc0 : 0x179f40) + 13 * 0x4c, 0x4c));
            assertEquals(163, item.getInt(0x10));
            assertEquals(2, item.getInt(0x18));
            assertEquals(60013, item.getShort(0x38) & 0xffff);
            assertEquals(222, item.getShort(0x3a));
            assertEquals(0, item.getInt(0x24), "The item definition has no separate arm animation");
            int delta = pal ? 0x280 : 0;
            var kiosk = view(Rac1HudImporter.overlayRange(overlay, 0x1c4530 + delta + 13 * 24, 24));
            for (int i = 0; i < 24; i++) assertEquals(economy.get(i), kiosk.get(i));
            var ammoActor = view(Rac1HudImporter.overlayRange(overlay, 0x1c9480 + delta + 13 * 0x40, 36));
            assertEquals(222, ammoActor.getInt(32));
            var assets = Rac1LevelAssets.load(image, 1);
            byte[] gadget = assets.gadgetClass(163);
            var classReader = MobyClassReader.of(gadget);
            var model = view(gadget);
            for (int seq = 0; seq < 4; seq++) {
                int off = classReader.sequenceOffset(seq);
                int first = off + 0x1c + Byte.toUnsignedInt(model.get(off + 0x10)) * 4;
                int events = Byte.toUnsignedInt(model.get(off + 0x12));
                assertEquals(seq == 0 ? 2 : 0, events);
                if (seq == 0) {
                    assertEquals(32 << 16 | 1, model.getInt(first));
                    assertEquals(128 << 16 | 2, model.getInt(first + 4));
                }
            }
            assertTrue(media.drawCueTick(1) > 0 && media.drawCueTick(2) > media.drawCueTick(1),
                    () -> "Unexpected cue crossings: " + media.drawCueTick(1) + "/" + media.drawCueTick(2));
            var fx = Rac1EffectBankImporter.read(assets, profile.imageSha1());
            assertEquals(VisibombMedia.BLAST_TEXTURE, fx.definitions().storedSpan(11)[0]);
            assertEquals(VisibombMedia.BLAST_TEXTURE, fx.definitions().storedSpan(13)[0]);
            assertEquals(64, media.staticNoise().width());
            assertEquals(32, media.blastParticle().width());
            assertIcons(media);
            assertEquals(List.of(11, 31, 1, 19), Arrays.stream(media.weapon().animations()).map(a -> a.keyCount()).toList());
            var attachment = Rac1AttachmentSampler.sample(media.weapon(), "sequence_1", 0, 0).orElseThrow();
            assertArrayEquals(new float[]{.2580514F, -.02877644F, .2938927F}, Arrays.copyOfRange(attachment, 12, 15), 1e-5F);
            assertEquals(List.of(8_708, 22_624, 11_424), media.weaponSounds().stream().map(clip -> clip.loopEnd()).toList());
            assertFalse(media.missileSounds().get(1).repeat());
            assertEquals(26_852, media.missileSounds().get(1).loopEnd());
            var art = media.weapon();
            float[] positions = new float[art.mesh().positions().length];
            var bones = Rac1AnimationEvaluator.evaluate(art.skeleton(), art.animations()[1], 0, 1);
            Rac1AnimationEvaluator.pose(art.mesh(), bones, positions, new float[positions.length]);
            assertArrayEquals(new float[]{-.147115F, -.411570F, .100972F, .308899F, .169342F, .823588F},
                    bounds(positions), 1e-5F);
            assertArrayEquals(new float[]{.090109F, -.064783F, -.147551F, .453332F, .051465F, .147551F},
                    bounds(media.missile().mesh().positions()), 1e-5F);
        }
    }

    private static void assertIcons(VisibombMedia media) throws Exception {
        assertEquals(4, media.icons().size());
        var sha = java.security.MessageDigest.getInstance("SHA-256");
        assertEquals("540175e3181923751972d56866db9fb8540cc4773a88680801715052040facb9",
                HexFormat.of().formatHex(sha.digest(media.icons().get(VisibombMedia.WEAPON_OFFER_FRAME).pixels())));
        assertEquals("1b12f4e99bcdb43a5c66b49bcd3adec3b9cbb199ab1af0870db22c83eff113c6",
                HexFormat.of().formatHex(sha.digest(media.icons().get(VisibombMedia.AMMO_OFFER_FRAME).pixels())));
        var emblem = media.icons().get(VisibombMedia.ACTIVE_FRAME).pixels();
        assertEquals("200d1ddbcda0ae939afd5ebfdc025d836eafbd303b8ab7f3e60e0e35aab778c7",
                HexFormat.of().formatHex(sha.digest(emblem)));
        int clear = 0;
        for (int i = 3; i < emblem.length; i += 4) if (emblem[i] == 0) clear++;
        assertEquals(421, clear);
    }

    private static float[] bounds(float[] positions) {
        var range = new float[]{999, 999, 999, -999, -999, -999};
        for (int i = 0; i < positions.length; i++) {
            int axis = i % 3;
            range[axis] = Math.min(range[axis], positions[i]);
            range[axis + 3] = Math.max(range[axis + 3], positions[i]);
        }
        return range;
    }

    private static ByteBuffer view(byte[] bytes) { return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN); }
}
