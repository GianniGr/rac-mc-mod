package com.github.giannigr.racmc.presentation.client.gold;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudImporter;
import com.github.giannigr.racmc.presentation.client.Rac1ImportedItemPose;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HexFormat;
import java.security.MessageDigest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

@EnabledIfSystemProperty(named = "racmc.isoImage", matches = ".+")
class RealDiscGoldWeaponArtTest {
    @Test
    void originalGoldMediaUsesTheNormalRigAndInheritedBindingForAllTenFamilies() throws Exception {
        var validator = new Rac1DiscValidator();
        try (var outcome = validator.inspect(Path.of(System.getProperty("racmc.isoImage")))) {
            assertTrue(outcome.isSupported());
            var image = outcome.image();
            var art = Rac1GoldWeaponArt.readVerified(image);
            assertEquals(9, art.overlays().size());
            assertEquals(10, art.icons().size());
            assertEquals(5, art.sounds().size());
            assertCue(art, Rac1GoldWeapon.BLASTER, 104, 0,
                    "1e3c36eec3a6ebb2002e123bb3ceea6748f63490afdba78d4185ba7bb75025b4");
            assertCue(art, Rac1GoldWeapon.BOMB_GLOVE, 90, 100,
                    "58bb577e221a1fdd295870d8c171c7ed03f20e6331074ae4bc1bdc41a1b9a385");
            assertCue(art, Rac1GoldWeapon.MINE_GLOVE, 88, 100,
                    "c6266599acbf90c5b85176a95b9540db1dbc69b33733702c63039070a68780f2");
            assertCue(art, Rac1GoldWeapon.GLOVE_OF_DOOM, 88, 100,
                    "c6266599acbf90c5b85176a95b9540db1dbc69b33733702c63039070a68780f2");
            assertCue(art, Rac1GoldWeapon.MORPH_O_RAY, 154, 0,
                    "2d1f7a778c880914a8326c78742e77228f3a149e391b34bdb95fa66207102a2e");
            assertEquals(128, art.environment().width());
            assertEquals(128, art.environment().height());

            var level = Rac1LevelAssets.load(image, 1);
            byte[] gs = level.gsRam();
            assertEquals("ad46a099a37e050a", hashPrefix(gs, 0x5c00, 128 * 128));
            assertEquals("eff66c0acf68d830", hashPrefix(gs, 0x5800, 1024));
            int minimum = 255, maximum = 0;
            byte[] environment = art.environment().pixels();
            for (int at = 0; at < environment.length; at += 4) {
                minimum = Math.min(minimum, environment[at] & 255);
                maximum = Math.max(maximum, environment[at] & 255);
            }
            assertEquals(120, minimum);
            assertEquals(255, maximum);
            var hud = Rac1HudImporter.readBanks(image, Rac1DiscTables.read(image).bytes());

            for (var weapon : Rac1GoldWeapon.values()) {
                var source = Rac1GoldWeaponArt.source(weapon);
                var normal = Rac1AssetExtractor.readGadgetAsset(level, source.gadgetClass());
                assertEquals(source.gadgetClass(), normal.classNumber());
                assertTrue(normal.attachmentChain(0).length > 0, weapon.id());
                assertTrue(normal.mesh().triangleCount() > 0, weapon.id());
                var overlay = art.overlays().get(weapon);
                assertEquals(weapon == Rac1GoldWeapon.DECOY_GLOVE, overlay == null);
                var frames = hud.decode(60000 + source.itemId());
                assertFalse(Arrays.equals(frames.getFirst().pixels(), art.icons().get(weapon).pixels()));
                assertArrayEquals(frames.get(4).pixels(), art.icons().get(weapon).pixels());

                for (var clip : normal.animations()) {
                    float time = clip.times()[clip.keyCount() - 1] / 2;
                    int sequence = Integer.parseInt(clip.name().substring("sequence_".length()));
                    var sample = Rac1ImportedItemPose.sample(normal, sequence, time);
                    assertEquals(normal.mesh().positions().length, sample.positions().length);
                    assertArrayEquals(Rac1AnimationEvaluator.evaluate(normal.skeleton(), clip, time, 1), sample.skin());
                    if (overlay == null) continue;

                    var packets = overlay.geometry().poseConverted(normal.classNumber(), sample.skin());
                    assertEquals(packetCount(weapon), packets.size(), weapon.id());
                    long kicks = 0;
                    for (var packet : packets) {
                        assertFalse(packet.vertices().isEmpty(), weapon.id());
                        for (var triangle : packet.triangles()) {
                            assertTrue(overlay.usesGold(triangle), weapon.id() + " lost inherited Gold AD-GIF");
                            kicks++;
                        }
                    }
                    assertTrue(kicks > 0, weapon.id());
                }
            }

            var normalDecoy = Rac1AssetExtractor.readAnimatedAsset(level, 203);
            assertEquals(1900, art.decoy().classNumber());
            assertEquals(normalDecoy.skeleton().jointCount(), art.decoy().skeleton().jointCount());
            assertNotEquals(normalDecoy.mesh().triangleCount(), art.decoy().mesh().triangleCount());
            assertFalse(Arrays.equals(normalDecoy.textures()[0].pixels(), art.decoy().textures()[0].pixels()));
            for (int sequence = 0; sequence < 3; sequence++) {
                assertTrue(Rac1ImportedItemPose.sample(art.decoy(), sequence, 0).positions().length > 0);
            }
        }
    }

    private static void assertCue(Rac1GoldWeaponArt art, Rac1GoldWeapon weapon, int cue, int bend, String pcmHash)
            throws Exception {
        var sound = art.sounds().get(weapon);
        assertNotNull(sound, weapon.id());
        assertEquals(cue, sound.clip().cueId(), weapon.id());
        assertEquals(bend, sound.pitchBendPercent(), weapon.id());
        var pcm = sound.clip().pcm();
        assertEquals(pcmHash, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(pcm)), weapon.id());
    }

    private static int packetCount(Rac1GoldWeapon family) {
        return switch (family) {
            case DEVASTATOR -> 1;
            case BOMB_GLOVE, PYROCITOR, BLASTER, MINE_GLOVE, MORPH_O_RAY -> 2;
            case GLOVE_OF_DOOM, TESLA_CLAW -> 3;
            case SUCK_CANNON -> 4;
            case DECOY_GLOVE -> 0;
        };
    }

    private static String hashPrefix(byte[] bytes, int offset, int size) throws Exception {
        var sha = MessageDigest.getInstance("SHA-256");
        sha.update(bytes, offset, size);
        return HexFormat.of().formatHex(sha.digest()).substring(0, 16);
    }
}
