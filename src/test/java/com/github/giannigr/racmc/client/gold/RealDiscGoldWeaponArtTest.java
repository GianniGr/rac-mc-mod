package com.github.giannigr.racmc.client.gold;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.asset.hud.Rac1HudImporter;
import com.github.giannigr.racmc.client.Rac1ImportedItemPose;
import com.github.giannigr.racmc.disc.Rac1DiscTables;
import com.github.giannigr.racmc.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.iso.Rac1DiscValidator;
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
            assertEquals(104, art.sounds().get(Rac1GoldWeapon.BLASTER).cueId());
            assertEquals(90, art.sounds().get(Rac1GoldWeapon.BOMB_GLOVE).cueId());
            assertEquals(88, art.sounds().get(Rac1GoldWeapon.MINE_GLOVE).cueId());
            assertEquals(88, art.sounds().get(Rac1GoldWeapon.GLOVE_OF_DOOM).cueId());
            assertEquals(154, art.sounds().get(Rac1GoldWeapon.MORPH_O_RAY).cueId());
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
