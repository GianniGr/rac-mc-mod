package com.github.giannigr.racmc.presentation.client.storyscene;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.storyscene.NovalisArrivalScene;
import com.github.giannigr.racmc.games.rac1.asset.storyscene.StoryScene;
import com.github.giannigr.racmc.games.rac1.asset.storyscene.StorySceneDescriptor;
import com.github.giannigr.racmc.games.rac1.asset.storyscene.StorySceneLanguage;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import java.util.Collections;
import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class StoryScenePlaybackTest {
    @Test
    void sourceTicksIncludePrerollClampAtEofAndStopOnRepeatedCleanup() {
        long start = 2_000_000_000L;
        var ntsc = new StoryScenePlayback();
        ntsc.start(start, NovalisArrivalScene.forRevision(Rac1DiscRevision.NTSC_U_V1_00).orElseThrow(), -6);
        assertEquals(-6, ntsc.tick(start - 1));
        assertEquals(-1, ntsc.tick(start + 99_999_999));
        assertEquals(0, ntsc.tick(start + 100_000_000));
        assertEquals(54, ntsc.tick(start + 1_000_000_000));
        assertFalse(ntsc.finished(ntsc.tick(start + 25_200_000_000L)));
        assertTrue(ntsc.finished(ntsc.tick(start + 26_000_000_000L)));
        assertEquals(1508, ntsc.tick(start + 1_000_000_000_000L));
        var pal = new StoryScenePlayback();
        pal.start(start, NovalisArrivalScene.forRevision(Rac1DiscRevision.PAL_V2_00).orElseThrow(), -6);
        assertEquals(0, pal.tick(start + 120_000_000));
        pal.close();
        pal.close();
        assertTrue(pal.finished(pal.tick(start)));
    }

    @Test
    void distinctSceneWaitsForFocusDuringPrepareAndKeepsExactTickAcrossRepeatedFocus() {
        var descriptor = new StorySceneDescriptor(Rac1DiscRevision.PAL_V2_00, 3, 8, "Synthetic scene",
                40, 8, 8, 0x134, List.of(907), List.of(new StorySceneDescriptor.ChunkRange(10, 1, 200)),
                11, Collections.nCopies(5, new StorySceneDescriptor.SpeechRange(0, 0)), 32000);
        var clock = new StoryScenePlayback();
        assertTrue(clock.focus(false, 10));
        assertFalse(clock.canStart());
        assertThrows(IllegalStateException.class, () -> clock.start(100, descriptor, 2));
        assertTrue(clock.focus(true, 1000));
        assertTrue(clock.canStart());
        clock.start(1000, descriptor, 2);
        assertEquals(0, clock.tick(1000));

        assertTrue(clock.focus(false, 74_001_000));
        assertFalse(clock.focus(false, 2_000_001_000));
        assertEquals(2, clock.tick(4_000_001_000L));
        assertTrue(clock.focus(true, 4_000_001_000L));
        assertEquals(2, clock.tick(4_000_001_000L));
        assertEquals(3, clock.tick(4_001_001_000L), "Retain the fractional source tick");
        assertTrue(clock.focus(false, 4_001_001_000L));
        assertTrue(clock.focus(true, 8_000_001_000L));
        assertFalse(clock.focus(true, 8_100_001_000L));
        assertEquals(3, clock.tick(8_000_001_000L));
        assertTrue(clock.finished(clock.tick(8_126_001_000L)));
    }

    @Test
    void temporaryFocusLossKeepsGameplayIsolatedUntilExit() {
        for (boolean started : new boolean[]{false, true}) {
            var clock = new StoryScenePlayback();
            try {
                clock.acquireAudio(() -> StorySceneAudio.acquire(() -> {}));
                if (started) {
                    clock.start(1000, NovalisArrivalScene.forRevision(Rac1DiscRevision.NTSC_U_V1_00)
                            .orElseThrow(), -6);
                }
                assertEquals(0f, StorySceneAudio.effectiveGain(0.45f, null));
                assertTrue(clock.focus(false, 3000));
                assertTrue(clock.audioCurrent());
                assertEquals(0f, StorySceneAudio.effectiveGain(0.45f, null), "Existing gameplay stays muted");
                assertEquals(0f, StorySceneAudio.effectiveGain(0.80f, null), "New gameplay starts muted");
                assertTrue(clock.focus(true, 4000));
                assertEquals(0f, StorySceneAudio.effectiveGain(0.45f, null), "Refocus keeps the same isolation");
                assertTrue(clock.focus(false, 5000));
                clock.close();
                clock.close();
                assertFalse(clock.focus(true, 6000));
                assertFalse(clock.canStart());
                assertTrue(clock.finished(clock.tick(6000)));
                assertEquals(0.45f, StorySceneAudio.effectiveGain(0.45f, null));
                assertEquals(0.80f, StorySceneAudio.effectiveGain(0.80f, null));
                clock.acquireAudio(() -> fail("Closed playback reacquired its mix"));
            } finally {
                clock.close();
            }
        }
    }

    @Test
    void novalisViewMatchesAuthoredForwardAndRoll() {
        var eye = new StoryScene.Vector(162.6f, 129.8f, 82.7f);
        var forward = new StoryScene.Vector(-0.8f, 0, 0.6f);
        var up = new StoryScene.Vector(0.36f, 0.8f, 0.48f);
        var camera = new StoryScene.Camera(eye, forward, up, 0.414f, false);
        var view = StorySceneScreen.transformCamera(camera, 16d / 9);
        assertEquals(NovalisLevel.sourceToWorld(eye.x(), eye.y(), eye.z()), view.eye());
        var q = new Quaternionf().rotationYXZ((float) Math.toRadians(180 - view.yaw()),
                (float) Math.toRadians(-view.pitch()), (float) Math.toRadians(-view.roll()));
        assertVector(NovalisLevel.sourceToWorldDirection(forward.x(), forward.y(), forward.z()).toVector3f(),
                q.transform(new Vector3f(0, 0, -1)));
        assertVector(NovalisLevel.sourceToWorldDirection(up.x(), up.y(), up.z()).toVector3f(),
                q.transform(new Vector3f(0, 1, 0)));
        assertEquals(0.414, Math.tan(Math.toRadians(view.verticalFov() / 2)) * (16d / 9), 0.00001);
    }

    @Test
    void privateVoiceStartsAtSourceSampleAndSilencesAlreadyQueuedReadsOnClose() throws Exception {
        var speech = new StoryScene.Speech(StorySceneLanguage.ENGLISH, 44056,
                new byte[]{1, 0, 2, 0, 3, 0});
        var voice = new StorySceneVoice(speech, 1);
        var queued = voice.getStream(null, null, false).get();
        assertEquals(44056, queued.getFormat().getSampleRate());
        assertEquals(2, queued.read(2).get());
        voice.close();
        voice.close();
        assertTrue(voice.isStopped());
        assertFalse(voice.canPlaySound());
        assertFalse(queued.read(16).hasRemaining());
    }

    private static void assertVector(Vector3f expected, Vector3f actual) {
        assertEquals(expected.x, actual.x, 0.00001);
        assertEquals(expected.y, actual.y, 0.00001);
        assertEquals(expected.z, actual.z, 0.00001);
    }
}
