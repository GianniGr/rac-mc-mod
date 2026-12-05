package com.github.giannigr.racmc.presentation.client.storyscene;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.openal.AL10.*;
import static org.lwjgl.openal.AL11.AL_SAMPLE_OFFSET;

import com.github.giannigr.racmc.games.rac1.asset.storyscene.StoryScene;
import com.github.giannigr.racmc.games.rac1.asset.storyscene.StorySceneLanguage;
import com.mojang.blaze3d.audio.Channel;
import com.mojang.blaze3d.audio.Library;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** Optional silent OpenAL transport smoke test; no window, world, assets, or default sound device. */
class StorySceneNativeAudioTest {
    @Test
    @EnabledIfEnvironmentVariable(named = "ALSOFT_DRIVERS", matches = "null")
    void retainedStreamingChannelPausesAndResumesWithoutSeeking() throws Exception {
        var audio = new Library();
        audio.init(null, false);
        try {
            var channel = audio.acquireChannel(Library.Pool.STREAMING);
            assertNotNull(channel);
            var sourceField = Channel.class.getDeclaredField("source");
            sourceField.setAccessible(true);
            int source = sourceField.getInt(channel);
            try (var voice = new StorySceneVoice(new StoryScene.Speech(StorySceneLanguage.ENGLISH, 44056,
                    new byte[44056 * 2 * 4]), 0)) {
                channel.attachBufferStream(voice.getStream(null, null, false).get());
                channel.play();
                awaitOffset(source, 0);
                for (int i = 0; i < 2; i++) {
                    StorySceneVoice.setPaused(channel, true);
                    assertEquals(AL_PAUSED, alGetSourcei(source, AL_SOURCE_STATE));
                    int at = alGetSourcei(source, AL_SAMPLE_OFFSET);
                    assertTrue(at > 0);
                    Thread.sleep(100);
                    assertEquals(at, alGetSourcei(source, AL_SAMPLE_OFFSET));
                    StorySceneVoice.setPaused(channel, false);
                    assertEquals(AL_PLAYING, alGetSourcei(source, AL_SOURCE_STATE));
                    assertTrue(alGetSourcei(source, AL_SAMPLE_OFFSET) >= at);
                    awaitOffset(source, at);
                }
                channel.stop();
                assertEquals(AL_STOPPED, alGetSourcei(source, AL_SOURCE_STATE));
            }
        } finally {
            audio.cleanup();
        }
    }

    private static void awaitOffset(int source, int minimum) throws InterruptedException {
        for (int i = 0; i < 30; i++) {
            if (alGetSourcei(source, AL_SAMPLE_OFFSET) > minimum) return;
            Thread.sleep(20);
        }
        fail("The null-device OpenAL stream did not advance");
    }
}
