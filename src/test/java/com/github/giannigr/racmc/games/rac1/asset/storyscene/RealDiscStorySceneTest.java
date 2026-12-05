package com.github.giannigr.racmc.games.rac1.asset.storyscene;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.Rac1TextureReader;
import com.github.giannigr.racmc.games.rac1.asset.storyscene.StorySceneImporter.TrackSelection;
import com.github.giannigr.racmc.presentation.client.shop.Rac1ShopMetalGeometry;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

class RealDiscStorySceneTest {
    @TempDir Path temp;

    @Test
    @EnabledIfEnvironmentVariable(named = "RACMC_P150_NTSC", matches = ".+")
    void ntsc() throws Exception {
        verify("RACMC_P150_NTSC", 60, 96, 1508, 49, 36, 259, StorySceneLanguage.FRENCH,
                List.of(107, 181, 261, 365, 761, 921, 1095, 1265));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "RACMC_P150_PAL", matches = ".+")
    void pal() throws Exception {
        verify("RACMC_P150_PAL", 50, 80, 1256, 41, 30, 215, StorySceneLanguage.GERMAN,
                List.of(89, 151, 217, 304, 634, 767, 912, 1054));
    }

    private void verify(String input, int hz, int stride, int end, int keys, int lastKeys, int subtitleStart,
                        StorySceneLanguage language, List<Integer> cuts) throws Exception {
        try (var manager = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("unused.json"))) {
            manager.verifyTemporarily(Path.of(System.getenv(input))).get(3, TimeUnit.MINUTES);
            assertTrue(manager.isReady(), "Full retail validation failed");
            try (var lease = manager.leaseCurrent()) {
                var descriptor = NovalisArrivalScene.forRevision(lease.revision()).orElseThrow();
                var scene = StorySceneImporter.load(lease, descriptor, language);
                assertEquals(lease.generation(), scene.generation());
                assertEquals(hz, scene.descriptor().ticksPerSecond());
                assertEquals(stride, scene.descriptor().stride());
                assertEquals(end, scene.descriptor().endTick());
                assertEquals(16, scene.descriptor().chunks().size());
                assertEquals(List.of(0, 10, 530, 1365), scene.rigs().stream().map(StoryScene.Rig::classId).toList());
                assertEquals(List.of(111, 75, 31, 34),
                        scene.rigs().stream().map(rig -> rig.skeleton().jointCount()).toList());
                assertEquals(6, scene.rigs().get(1).metal().size());
                assertNotNull(scene.rigs().get(1).chrome());
                for (var rig : scene.rigs()) assertFalse(rig.materials().isEmpty());
                verifyActorTextureBytes(lease, scene);
                assertEquals(keys, scene.actorKeyCount(0, 0));
                assertEquals(lastKeys, scene.actorKeyCount(end - 1, 3));
                var actualCuts = new ArrayList<Integer>();
                for (int tick = 0; tick < end; tick++) {
                    if (scene.camera(tick).cut()) actualCuts.add(tick);
                    assertEquals(0.41411173f, scene.camera(tick).horizontalHalfTangent());
                }
                assertEquals(cuts, actualCuts);
                assertEquals(162.598633, scene.camera(0).eye().x(), 0.00001);
                assertEquals(-0.9424, scene.camera(0).forward().x(), 0.001);
                assertEquals(-0.00329, scene.camera(0).forward().y(), 0.001);
                assertEquals(0.33439, scene.camera(0).forward().z(), 0.001);
                for (int slot = 0; slot < 4; slot++) {
                    var snap = scene.actor(cuts.getFirst(), slot);
                    var next = scene.actor(cuts.getFirst() + 1, slot);
                    assertEquals(next.position(), snap.position());
                    assertArrayEquals(next.skin(), snap.skin());
                    for (int tick = 0; tick < end; tick += 13) {
                        for (float value : scene.actor(tick, slot).skin()) assertTrue(Float.isFinite(value));
                    }
                }
                assertEquals(162.006531, scene.actor(cuts.getFirst(), 2).position().x(), 0.00002);
                assertTrue(scene.subtitle(subtitleStart - 1).isEmpty());
                assertTrue(scene.subtitle(subtitleStart).isPresent());
                var speech = scene.speech().orElseThrow();
                assertEquals(language, speech.language());
                assertEquals(44056, speech.sampleRate());
                assertEquals(1081584, speech.samples());
                assertEquals(-6, scene.speechStartTick());
                assertEquals(6 * 44056 / hz, scene.speechSampleAt(0));
                assertEquals(speech.samples(), scene.speechSampleAt(end));
                verifyIndependentTracks(lease, descriptor, subtitleStart);
                var clank = scene.rigs().get(1);
                var chrome = Rac1ShopMetalGeometry.fromGadget(clank.classId(), clank.metalSource(), clank.metal());
                for (int tick = 0; tick < end; tick += 13) {
                    var actor = scene.actor(tick, 1);
                    var packets = chrome.pose(clank.classId(), actor.packedSkin());
                    assertEquals(6, packets.size());
                    assertTrue(packets.stream().mapToInt(packet -> packet.triangles().size()).sum() > 0);
                }
                assertTrue(lease.isCurrent());
            }
            try (var stale = manager.leaseCurrent()) {
                var descriptor = NovalisArrivalScene.forRevision(stale.revision()).orElseThrow();
                manager.invalidateLeases();
                assertFalse(stale.isCurrent());
                assertThrows(IOException.class, () -> StorySceneImporter.load(stale, descriptor, language));
            }
        }
    }

    private static void verifyActorTextureBytes(Rac1MediaLease lease, StoryScene scene) throws Exception {
        var assets = Rac1LevelAssets.load(lease, scene.descriptor().level());
        var index = assets.coreIndex();
        for (var rig : scene.rigs()) {
            byte[] slots = index.mobyClass(rig.classId()).textureSlots();
            for (var binding : rig.materials().entrySet()) {
                int selector = binding.getKey();
                var material = binding.getValue();
                int id = Byte.toUnsignedInt(slots[selector]);
                assertEquals(id, material.textureIndex());
                var entry = index.mobyTextures().get(id);
                var legacy = Rac1TextureReader.read(assets.coreData(), index.texturesBase(), assets.gsRam(), entry);
                assertEquals(legacy.width(), material.texture().width());
                assertEquals(legacy.height(), material.texture().height());
                assertArrayEquals(legacy.pixels(), material.texture().pixels(),
                        "Story rig class " + rig.classId() + ", selector " + selector);
            }
        }
    }

    private static void verifyIndependentTracks(Rac1MediaLease lease,
                                                StorySceneDescriptor descriptor, int subtitleStart) throws IOException {
        var languages = StorySceneLanguage.values();
        var expected = EnumSet.allOf(StorySceneLanguage.class);
        var voiceHashes = new HashSet<Integer>();
        var subtitleHashes = new HashSet<Integer>();
        for (int i = 0; i < languages.length; i++) {
            var subtitle = languages[i];
            var voice = languages[(i + 1) % languages.length];
            var scene = StorySceneImporter.load(lease, descriptor, new TrackSelection(true, subtitle, true, voice));
            assertEquals(expected, scene.subtitleLanguages());
            assertEquals(expected, scene.speechLanguages());
            assertEquals(subtitle, scene.subtitleLanguage().orElseThrow());
            assertTrue(scene.subtitle(subtitleStart).isPresent());
            int subtitleHash = IntStream.range(0, descriptor.endTick())
                    .map(tick -> scene.subtitle(tick).hashCode())
                    .reduce(1, (hash, row) -> 31 * hash + row);
            assertTrue(subtitleHashes.add(subtitleHash), "Duplicate subtitle presentation for " + subtitle);
            var speech = scene.speech().orElseThrow();
            assertEquals(voice, speech.language());
            assertEquals(1081584, speech.samples());
            assertTrue(voiceHashes.add(Arrays.hashCode(speech.pcm())), "Duplicate voice presentation for " + voice);
        }
    }
}
