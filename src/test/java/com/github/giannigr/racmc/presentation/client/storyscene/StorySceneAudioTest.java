package com.github.giannigr.racmc.presentation.client.storyscene;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.storyscene.StoryScene;
import com.github.giannigr.racmc.games.rac1.asset.storyscene.StorySceneLanguage;
import java.util.ArrayDeque;
import org.junit.jupiter.api.Test;

class StorySceneAudioTest {
    @Test
    void latestRequestedWorldAndMusicGainsReturnAndStaleReleaseCannotUnmuteAnotherScene() {
        var executor = new ArrayDeque<Runnable>();
        float[] requested = {0.35f, 0.62f};
        float[] nativeGain = requested.clone();
        Runnable refresh = () -> executor.add(() -> {
            for (int i = 0; i < nativeGain.length; i++) {
                nativeGain[i] = StorySceneAudio.effectiveGain(requested[i], null);
            }
        });
        var voice = voice();
        var first = StorySceneAudio.acquire(refresh);
        try {
            first.admit(voice);
            assertThrows(IllegalStateException.class, () -> first.admit(voice));
            assertTrue(StorySceneAudio.admits(voice));
            assertEquals(0.7f, StorySceneAudio.effectiveGain(0.7f, voice));
            assertEquals(0f, StorySceneAudio.effectiveGain(0.7f, voice()));
            executor.remove().run();
            assertArrayEquals(new float[]{0, 0}, nativeGain);
            requested[0] = 0.15f;
            assertEquals(0f, StorySceneAudio.effectiveGain(requested[0], null));
            voice.close();
            assertFalse(StorySceneAudio.admits(voice));
            assertEquals(0f, StorySceneAudio.effectiveGain(0.7f, voice));
            first.close();
            assertEquals(0f, StorySceneAudio.effectiveGain(0.7f, voice));
            try (var next = StorySceneAudio.acquire(refresh)) {
                assertTrue(next.current());
                first.close();
                executor.remove().run(); // First owner's restore was still queued.
                executor.remove().run();
                assertArrayEquals(new float[]{0, 0}, nativeGain);
            }
            executor.remove().run();
            assertArrayEquals(requested, nativeGain);
            assertTrue(executor.isEmpty());
        } finally {
            first.close();
            voice.close();
        }
    }

    @Test
    void multipleExactCinematicCuesCanPlayButTheirLateChannelsStayMutedAfterRelease() {
        try (var confirmation = voice(); var flight = voice(); var gameplay = voice()) {
            try (var mix = StorySceneAudio.acquire(() -> {})) {
                mix.admit(confirmation);
                mix.admit(flight);
                assertEquals(.5f, StorySceneAudio.effectiveGain(.5f, confirmation));
                assertEquals(.4f, StorySceneAudio.effectiveGain(.4f, flight));
                assertEquals(0f, StorySceneAudio.effectiveGain(.7f, gameplay));
                assertEquals(0f, StorySceneAudio.effectiveGain(.7f, null));
            }
            assertEquals(0f, StorySceneAudio.effectiveGain(.5f, confirmation));
            assertEquals(0f, StorySceneAudio.effectiveGain(.4f, flight));
            assertEquals(.7f, StorySceneAudio.effectiveGain(.7f, null));
        }
    }

    @Test
    void soundReloadInvalidatesMixAndPendingNarrationWithoutPoisoningNextOwner() {
        var voice = voice();
        try (voice; var old = StorySceneAudio.acquire(() -> {})) {
            old.admit(voice);
            StorySceneAudio.reload(null);
            assertFalse(old.current());
            assertFalse(StorySceneAudio.admits(voice));
            assertEquals(0.45f, StorySceneAudio.effectiveGain(0.45f, null));
            try (var next = StorySceneAudio.acquire(() -> {})) {
                old.close();
                assertTrue(next.current());
                assertFalse(StorySceneAudio.admits(voice));
                assertEquals(0f, StorySceneAudio.effectiveGain(0.45f, null));
            }
        }
    }

    private static StorySceneVoice voice() {
        return new StorySceneVoice(new StoryScene.Speech(StorySceneLanguage.ENGLISH, 32000, new byte[8]), 0);
    }
}
