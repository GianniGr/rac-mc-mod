package com.github.giannigr.racmc.client.storyscene;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.asset.storyscene.StoryScene;
import com.github.giannigr.racmc.asset.storyscene.StorySceneLanguage;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class StoryScenePlaybackTest {
    @Test
    void sourceTicksIncludePrerollClampAtEofAndStopOnRepeatedCleanup() {
        long start = 2_000_000_000L;
        var ntsc = new StoryScenePlayback(start, 60, -6, 1508);
        assertEquals(-6, ntsc.tick(start - 1));
        assertEquals(-1, ntsc.tick(start + 99_999_999));
        assertEquals(0, ntsc.tick(start + 100_000_000));
        assertEquals(54, ntsc.tick(start + 1_000_000_000));
        assertFalse(ntsc.finished(ntsc.tick(start + 25_200_000_000L)));
        assertTrue(ntsc.finished(ntsc.tick(start + 26_000_000_000L)));
        assertEquals(1508, ntsc.tick(start + 1_000_000_000_000L));
        var pal = new StoryScenePlayback(start, 50, -6, 1256);
        assertEquals(0, pal.tick(start + 120_000_000));
        pal.close();
        pal.close();
        assertTrue(pal.finished(pal.tick(start)));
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
