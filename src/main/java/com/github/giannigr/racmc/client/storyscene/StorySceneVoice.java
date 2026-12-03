package com.github.giannigr.racmc.client.storyscene;

import com.github.giannigr.racmc.asset.storyscene.StoryScene;
import com.github.giannigr.racmc.client.sound.Rac1PcmStream;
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
    private volatile boolean stopped;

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
        return CompletableFuture.completedFuture(stream);
    }

    @Override public void tick() {}
    @Override public boolean isStopped() { return stopped; }
    @Override public boolean canPlaySound() { return !stopped; }

    @Override public void close() {
        stopped = true;
        stream.close();
    }
}
