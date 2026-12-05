package com.github.giannigr.racmc.games.rac1.asset.ryno;

import com.github.giannigr.racmc.games.rac1.asset.MobyClassReader;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudImporter;
import com.github.giannigr.racmc.presentation.client.Rac1ImportedItemPose;
import com.github.giannigr.racmc.presentation.client.ryno.RynoView;
import com.github.giannigr.racmc.presentation.client.ryno.RynoViewTest;
import com.github.giannigr.racmc.presentation.client.shop.RynoShopPresentationTest;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscImage;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.gameplay.weapons.ryno.RynoAim;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Source geometry, retail behavior/media records and shipping import on the two admitted revisions. */
class RealDiscRynoTest {
    private static final Pattern ISO_PATH = Pattern.compile("(?i)[a-z]:[\\\\/][^\\r\\n]*?\\.iso\\b");

    @Test void ntsc() { inspect("RACMC_P82_NTSC_POINTER", Rac1DiscRevision.NTSC_U_V1_00); }
    @Test void pal() { inspect("RACMC_P82_PAL_POINTER", Rac1DiscRevision.PAL_V2_00); }

    private static void inspect(String variable, Rac1DiscRevision revision) {
        String selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank(), "Private R.Y.N.O. disc pointer not supplied");
        try (var checked = new Rac1DiscValidator().inspect(readPointer(Path.of(selection)))) {
            assertTrue(checked.isSupported());
            var image = checked.image();
            assertEquals(revision, image.revision());
            var profile = Rac1DiscCatalog.supported().profiles().stream()
                    .filter(p -> p.revision() == revision).findFirst().orElseThrow();
            var media = RynoArt.readVerified(image, profile.imageSha1());
            records(image, revision == Rac1DiscRevision.PAL_V2_00);
            geometry(image, media);
            iconsAndAudio(image, media);
            RynoViewTest.retail(media.launcher());
            RynoShopPresentationTest.retail(image, profile);
        } catch (Exception failure) {
            fail("Verified R.Y.N.O. fixture failed (" + failure.getClass().getSimpleName()
                    + " at " + failure.getStackTrace()[0] + ")");
        }
    }

    private static void records(Rac1DiscImage image, boolean pal) throws Exception {
        var boot = image.readFile(pal ? "SCES_509.16" : "SCUS_971.99", 8 * 1024 * 1024);
        var economy = view(Rac1HudImporter.elfRange(boot, (pal ? 0x1e02b0 : 0x1dffb0) + 23 * 24, 24));
        assertEquals(150_000, economy.getInt(0));
        assertEquals(150_000, economy.getInt(4));
        assertEquals(20, economy.getShort(8));
        assertEquals(50, economy.getShort(10));
        assertEquals(1, economy.getShort(12));
        assertEquals(50, economy.getShort(14));
        assertEquals(25, economy.getShort(18));

        var tables = Rac1DiscTables.read(image);
        var header = Rac1LevelHeader.read(image, tables.levelSector(1));
        long base = Rac1LevelData.read(image, header).base();
        var parts = view(image.readBytes(base, 8));
        assertTrue(parts.getInt(0) >= 0 && parts.getInt(4) > 0 && parts.getInt(4) <= 4 * 1024 * 1024);
        byte[] overlay = image.readBytes(base + parts.getInt(0), parts.getInt(4));
        if (WadDecoder.isWad(overlay)) overlay = WadDecoder.decode(overlay, -1);
        var row = view(Rac1HudImporter.overlayRange(overlay, (pal ? 0x179fc0 : 0x179f40) + 23 * 0x4c, 0x4c));
        assertEquals(RynoArt.LAUNCHER_CLASS, row.getInt(0x10));
        assertEquals(2, row.getInt(0x18));
        assertEquals(81, row.getInt(0x24));
        assertEquals(-1, row.getInt(0x28));
        assertEquals(-1, row.getInt(0x2c));
        assertEquals(1, row.getInt(0x30));
        assertEquals(RynoArt.ICON, Short.toUnsignedInt(row.getShort(0x38)));
        assertEquals(RynoArt.AMMO_CLASS, Short.toUnsignedInt(row.getShort(0x3a)));
        var ammo = view(Rac1HudImporter.overlayRange(overlay, 0x1c9480 + (pal ? 0x280 : 0) + 23 * 0x40, 0x40));
        assertEquals(RynoArt.AMMO_CLASS, ammo.getInt(0x20));
        assertEquals(-.2f, ammo.getFloat(0x18), 1e-6f);

        // MIPS immediate operands at the regional scale-count / creation / seven-shot comparison sites.
        checkImmediate(overlay, pal ? 0x2e67c0 : 0x2e53f0, 9, 9);
        checkImmediate(overlay, pal ? 0x2e6920 : 0x2e5548, 11, 7);
        checkImmediate(overlay, pal ? 0x2e693c : 0x2e5564, 9, 60);
        checkImmediate(overlay, pal ? 0x2e6b4c : 0x2e5774, 9, 457);
        checkImmediate(overlay, pal ? 0x2e6c28 : 0x2e5850, 9, 250);
        checkImmediate(overlay, pal ? 0x2e6f10 : 0x2e5b38, 9, 5);
    }

    private static void checkImmediate(byte[] overlay, int address, int opcode, int count) throws Exception {
        int instruction = view(Rac1HudImporter.overlayRange(overlay, address, 4)).getInt();
        assertEquals(opcode, instruction >>> 26);
        assertEquals(count, instruction & 0xffff);
    }

    private static void geometry(Rac1DiscImage image, RynoArt.Media media) throws Exception {
        var art = media.launcher();
        var idle = RynoView.sample(art, 1, 0);
        var bounds = Rac1ImportedItemPose.bounds(idle.vertices());
        assertArrayEquals(new float[]{-.2864883f, -.41460544f, -.3130253f, .72115844f, .4976296f, .9859715f},
                bounds, 1e-6f);
        for (int barrel = 0; barrel < 9; barrel++) {
            var socket = idle.sockets()[barrel];
            assertTrue(RynoAim.socket(barrel).toVector3f().distance(socket) < 1e-5f);
            assertTrue(idle.bores()[barrel].z > .99999f);
            double plane = Double.NEGATIVE_INFINITY;
            for (int index : art.mesh().indices()) {
                int p = index * 3;
                if (Math.hypot(idle.vertices()[p] - socket.x, idle.vertices()[p + 1] - socket.y) < .080) {
                    plane = Math.max(plane, idle.vertices()[p + 2]);
                }
            }
            assertEquals(socket.z, plane, .0002);
        }
        var level = Rac1LevelAssets.load(image, 1);
        var hero = Rac1AssetExtractor.readAnimatedAsset(level, 0);
        var hand = hero.attachmentChain(0);
        assertEquals(56, hand[hand.length - 1]);
        var stance = Arrays.stream(hero.animations()).filter(a -> a.name().equals("ratchet_sequence_81")).findFirst().orElseThrow();
        var palm = new Matrix4f().set(Rac1AnimationEvaluator.evaluateChain(hero.skeleton(), stance, 0), 56 * 16);
        assertTrue(palm.transformDirection(new Vector3f(1, 0, 0)).normalize().y > .997f);
        assertTrue(palm.transformDirection(new Vector3f(0, 0, 1)).normalize().x > .996f);
        assertEquals(184, media.missile().mesh().triangleCount());
        assertEquals(190, media.ammo().mesh().triangleCount());
        assertEquals(2, media.ammo().textures().length);
        assertEquals(320, media.flash().mesh().triangleCount());
        assertArrayEquals(new float[]{-.26108226f, -.17510709f, -.17510709f, .42392445f, .17510709f, .17510709f},
                Rac1ImportedItemPose.bounds(media.missile().mesh().positions()), 1e-6f);

        byte[] model = level.gadgetClass(RynoArt.LAUNCHER_CLASS);
        int sequence = MobyClassReader.of(model).sequenceOffset(0);
        var data = view(model);
        assertEquals(2, data.get(sequence + 0x12));
        int firstSound = sequence + 0x1c + Byte.toUnsignedInt(data.get(sequence + 0x10)) * 4;
        assertEquals(8 << 16, data.getInt(firstSound));
        assertEquals((64 << 16) | 1, data.getInt(firstSound + 4));
    }

    private static void iconsAndAudio(Rac1DiscImage image, RynoArt.Media media) throws Exception {
        var toc = view(Rac1DiscTables.read(image).bytes());
        var hud = view(image.readSectors(toc.getInt(0x14f8), toc.getInt(0x14fc)));
        int frameTable = hud.getInt(8);
        int icon = hud.getInt(4);
        while (icon < frameTable && Short.toUnsignedInt(hud.getShort(icon)) != RynoArt.ICON) icon += 8;
        assertTrue(icon < frameTable);
        assertEquals(4, hud.getShort(icon + 2));
        assertEquals(62, hud.getShort(icon + 4));
        int[] pages = {34, 116, 35, 117};
        for (int i = 0; i < pages.length; i++) {
            int row = frameTable + (62 + i) * 4;
            assertEquals(5 + i, hud.getShort(row));
            assertEquals(pages[i], hud.getShort(row + 2));
        }
        var active = media.icons().get(RynoArt.ACTIVE_FRAME);
        assertEquals("4337036ca2b2d28324bd88cda75c0703d86bc5f46da8fdeaa1c2cdc8ffa5a08e",
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(active.pixels())));
        assertEquals("4a8449ad6c845e90d98c868721aa1f8f6de8710cbabf89002afddf834507d6e3",
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(media.icons().get(RynoArt.AMMO_OFFER_FRAME).pixels())));
        var audio = media.audio();
        assertEquals(157, audio.drawFirst().cueId());
        assertEquals(158, audio.drawSecond().cueId());
        assertEquals(160, audio.launch().cueId());
        assertEquals(List.of(159, 159, 159), audio.impact().stream().map(layer -> layer.clip().cueId()).toList());
        assertEquals(List.of(0, 20, 50), audio.impact().stream().map(RynoAudio.Layer::delay240).toList());
        assertEquals(List.of(72800, 53704, 53704), audio.impact().stream().map(layer -> layer.clip().pcm().length).toList());
        assertTrue(media.effects().containsKey(new EffectAssetRef(media.discSha1(), 1, EffectAssetRef.Bank.FX, 35)));
        assertTrue(media.effects().containsKey(new EffectAssetRef(media.discSha1(), 1, EffectAssetRef.Bank.PARTICLE, 0)));
    }

    private static Path readPointer(Path path) throws Exception {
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

    private static ByteBuffer view(byte[] bytes) { return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN); }
}
