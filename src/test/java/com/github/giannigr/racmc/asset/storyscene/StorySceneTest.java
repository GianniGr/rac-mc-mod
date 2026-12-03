package com.github.giannigr.racmc.asset.storyscene;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.asset.Rac1Skeleton;
import com.github.giannigr.racmc.iso.Rac1DiscRevision;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StorySceneTest {
    private static final StorySceneDescriptor.SpeechRange MISSING = new StorySceneDescriptor.SpeechRange(0, 0);
    private static final StorySceneDescriptor DESCRIPTOR = new StorySceneDescriptor(Rac1DiscRevision.NTSC_U_V1_00,
            3, 9, null, 47, 4, 7, 0x134, List.of(907),
            List.of(new StorySceneDescriptor.ChunkRange(10, 2, 1100),
                    new StorySceneDescriptor.ChunkRange(12, 1, 1100)), 13,
            List.of(new StorySceneDescriptor.SpeechRange(8, 1), MISSING, MISSING, MISSING, MISSING), 44056);
    private static final StoryScene.Rig RIG = new StoryScene.Rig(907, 1, new Rac1Skeleton(
            new float[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1},
            new int[]{-1}, new float[3]), null, Map.of(), List.of(), null, null);

    @Test
    void irregularDescriptorUsesItsOwnCameraActorAndSubtitleData() throws Exception {
        var first = decode(fixture(0), 0);
        var last = decode(fixture(1), 1);
        var scene = StorySceneImporter.assemble(DESCRIPTOR, 17, List.of(RIG), List.of(first, last),
                StorySceneLanguage.FRENCH, null);
        assertEquals("L03 S9", scene.descriptor().displayName());
        assertEquals(17, scene.generation());
        assertEquals(0.35f, scene.camera(0).horizontalHalfTangent());
        assertEquals(0.65f, scene.camera(3).horizontalHalfTangent());
        assertEquals(0, scene.camera(0).forward().x(), 0.00001);
        assertEquals(-1, scene.camera(0).forward().z());
        assertEquals(1, scene.camera(0).up().y());
        assertTrue(scene.camera(3).cut());
        assertEquals(first.cameras().getLast(), scene.camera(4));
        assertEquals(3, scene.actorKeyCount(6, 0));
        assertEquals(5, scene.actor(1, 0).position().x(), 0.001);
        assertEquals(20, scene.actor(3, 0).position().x(), 0.001);
        assertArrayEquals(scene.actor(3, 0).skin(), scene.actor(4, 0).skin());
        assertEquals(907, scene.actor(6, 0).rig().classId());
        assertEquals("fr", scene.subtitle(1).orElseThrow());
        assertTrue(scene.subtitle(2).isEmpty());
        assertTrue(scene.speech().isEmpty());
        assertEquals(0, scene.speechSampleAt(4));
        assertThrows(IndexOutOfBoundsException.class, () -> scene.camera(7));
    }

    @Test
    void malformedRequiredPointersFramesSubtitlesAndSeamsFailClosed() throws Exception {
        for (int[] mutation : new int[][]{{16, Integer.MAX_VALUE}, {20, Integer.MIN_VALUE}, {192, 908},
                {204, 4}, {236, Integer.MAX_VALUE}, {1028, 0}, {1040, 0}}) {
            var raw = fixture(0);
            raw.putInt(mutation[0], mutation[1]);
            assertThrows(IOException.class, () -> decode(raw, 0), "offset " + mutation[0]);
        }
        var wrongSeam = fixture(1);
        wrongSeam.putFloat(32, 99);
        var first = decode(fixture(0), 0);
        var last = decode(wrongSeam, 1);
        assertThrows(IOException.class, () -> StorySceneImporter.assemble(DESCRIPTOR, 0, List.of(RIG),
                List.of(first, last), StorySceneLanguage.ENGLISH, null));
    }

    @Test
    void verifiedDirectoryExtentsAndSelectedSpeechFallback() throws Exception {
        var header = ByteBuffer.allocate(0x2434).order(ByteOrder.LITTLE_ENDIAN);
        int record = 0x184 + 9 * 0x250;
        header.putInt(record, 8).putInt(record + 0x134, 10).putInt(record + 0x138, 12).putInt(record + 0x13c, 13);
        var availability = StorySceneImporter.directory(header.array(), DESCRIPTOR, 14 * 2048);
        assertThrows(IOException.class, () -> StorySceneImporter.directory(header.array(), DESCRIPTOR, 13 * 2048));
        header.putInt(record + 0x138, 11);
        assertThrows(IOException.class, () -> StorySceneImporter.directory(header.array(), DESCRIPTOR, 14 * 2048));
        assertEquals(List.of(StorySceneLanguage.ENGLISH, StorySceneLanguage.FRENCH, StorySceneLanguage.GERMAN,
                StorySceneLanguage.SPANISH, StorySceneLanguage.ITALIAN, StorySceneLanguage.ENGLISH),
                List.of("en_us", "fr_FR", "de-de", "es_mx", "it_IT", "ja_jp").stream()
                        .map(StorySceneLanguage::fromLocale).toList());

        var vag = ByteBuffer.allocate(48).putInt(0x56414770).putInt(0x20).putInt(12, 16).putInt(16, 44056);
        byte[] frame = new byte[16];
        frame[1] = 1;
        var offsets = new ArrayList<Long>();
        StorySceneImporter.ReadRange source = (off, bytes) -> {
            offsets.add(off);
            return bytes == 48 ? vag.array() : frame;
        };
        var speech = StorySceneImporter.speech(availability, StorySceneLanguage.ITALIAN, 44056, source);
        assertEquals(StorySceneLanguage.ENGLISH, speech.language());
        assertEquals(28, speech.samples());
        assertEquals(List.of(8L * 2048, 8L * 2048 + 48), offsets);
        assertNull(StorySceneImporter.speech(List.of(MISSING, MISSING, MISSING, MISSING, MISSING),
                StorySceneLanguage.SPANISH, 44056, (off, n) -> fail("Absent speech performed a read")));
        vag.putInt(12, 4096);
        assertThrows(IOException.class, () -> StorySceneImporter.speech(availability,
                StorySceneLanguage.ENGLISH, 44056, source));
        vag.putInt(12, 16);
        frame[1] = 0;
        assertThrows(IOException.class, () -> StorySceneImporter.speech(availability,
                StorySceneLanguage.ENGLISH, 44056, source));
    }

    private static StoryScene.Chunk decode(ByteBuffer raw, int index) throws IOException {
        return new StorySceneChunkReader(raw.array()).read(DESCRIPTOR, index, List.of(RIG));
    }

    private static ByteBuffer fixture(int chunk) {
        var raw = ByteBuffer.allocate(1100).order(ByteOrder.LITTLE_ENDIAN);
        int cameras = 32, actor = 192, sequence = 208, positions = 348;
        raw.putShort(0, (short) 7).putShort(8, (short) -2).putShort(12, (short) 1)
                .putInt(16, cameras).putInt(20, actor).putInt(actor, 907).putInt(actor + 12, positions);
        for (int tick = 0; tick <= (chunk == 0 ? 4 : 3); tick++) {
            int global = 4 * chunk + tick;
            int camera = cameras + 32 * tick;
            raw.putFloat(camera, global).putInt(camera + 12, global == 3 ? 1 : 0)
                    .putFloat(camera + 28, global < 3 ? 0.35f : 0.65f);
        }
        raw.put(sequence + 16, (byte) 3).put(sequence + 18, (byte) 255);
        for (int key = 0; key < 3; key++) {
            int relative = 44 + 32 * key, frame = sequence + relative;
            raw.putInt(sequence + 28 + key * 4, relative).putFloat(frame, 0.5f)
                    .putShort(frame + 6, (short) 1).putShort(frame + 8, (short) 8)
                    .putShort(frame + 12, (short) 8).putShort(frame + 22, (short) 32767);
            raw.putFloat(positions + key * 16, 20 * chunk + 10 * key);
        }
        if (chunk == 0) {
            raw.putInt(4, 1024).putShort(1028 - 2, (short) 1).putShort(1040, (short) -1)
                .putShort(1042, (short) -1);
            for (int i = 0; i < 5; i++) raw.putShort(1028 + i * 2, (short) (32 + (i == 1 ? 3 : 0)));
            raw.put(1056, (byte) 'e').put(1057, (byte) 'n').put(1059, (byte) 'f').put(1060, (byte) 'r');
        }
        return raw;
    }
}
