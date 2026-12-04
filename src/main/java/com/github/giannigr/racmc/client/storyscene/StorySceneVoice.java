package com.github.giannigr.racmc.client.storyscene;

import com.github.giannigr.racmc.asset.storyscene.StoryScene;
import com.github.giannigr.racmc.client.sound.Rac1PcmStream;
import com.mojang.blaze3d.audio.Channel;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.ConstantFloat;

/** One non-spatial, local sound channel; closing also invalidates a queued audio read. */
final class StorySceneVoice extends AbstractSoundInstance implements TickableSoundInstance, AutoCloseable {
    private final Rac1PcmStream stream;
    private CompletableFuture<AudioStream> reserved;
    private volatile boolean stopped;
    private volatile boolean paused;

    StorySceneVoice(StoryScene.Speech speech, int firstSample) {
        super(ResourceLocation.fromNamespaceAndPath("racmc", "story_scene/voice"),
                SoundSource.PLAYERS, RandomSource.create(0));
        stream = new Rac1PcmStream(speech.pcm(), speech.sampleRate(), firstSample);
        relative = true;
        attenuation = Attenuation.NONE;
    }

    @Override public WeighedSoundEvents resolve(SoundManager manager) {
        sound = new Sound(location, ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE,
                true, false, 16);
        return new WeighedSoundEvents(location, null);
    }

    @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound selected,
                                                               boolean loop) {
        return reserved == null ? CompletableFuture.completedFuture(stream) : reserved;
    }

    @Override public void tick() {}
    @Override public boolean isStopped() { return stopped; }
    @Override public boolean canPlaySound() { return !stopped; }

    void play(SoundManager manager) {
        reserved = new CompletableFuture<>();
        manager.play(this);
        var handle = StorySceneAudio.engine(manager).racmc$musicChannels().get(this);
        if (handle == null) {
            close();
            return;
        }
        // Mark the exact channel before the asynchronous stream can attach. A late start stays silent.
        handle.execute(channel -> ((StorySceneChannel) channel).racmc$bindStoryNarration(this, false));
        reserved.complete(stream);
    }

    /** One native source is retained across focus loss, including its already-buffered samples. */
    void pause(SoundManager manager, boolean pause) {
        if (paused == pause || stopped) return;
        paused = pause;
        var handle = StorySceneAudio.engine(manager).racmc$musicChannels().get(this);
        if (handle != null) handle.execute(channel -> {
            if (StorySceneAudio.admits(this)) setPaused(channel, pause);
        });
    }

    /** The engine posts this on its executor after attaching and starting the stream. */
    void attached(Channel channel) {
        if (!StorySceneAudio.admits(this)) {
            channel.stop();
            return;
        }
        setPaused(channel, paused);
        ((StorySceneChannel) channel).racmc$bindStoryNarration(this, true);
    }

    static void setPaused(Channel channel, boolean paused) {
        if (paused) channel.pause();
        else channel.unpause();
    }

    @Override public void close() {
        stopped = true;
        if (reserved != null) reserved.cancel(false);
        stream.close();
    }
}
