package com.github.giannigr.racmc.presentation.client.shiptravel;

import com.github.giannigr.racmc.presentation.client.sound.Rac1PcmStream;
import com.github.giannigr.racmc.presentation.client.storyscene.StorySceneAudio;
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

/** The chosen transition-bank cue, owned by one local preview. */
final class ShipTravelCue extends AbstractSoundInstance implements TickableSoundInstance, AutoCloseable {
    private final Rac1PcmStream stream;
    private final CompletableFuture<AudioStream> reserved = new CompletableFuture<>();
    private volatile boolean stopped;

    ShipTravelCue(int variant, byte[] pcm, float sampleRate, float gain) {
        super(ResourceLocation.fromNamespaceAndPath("racmc", "ship_travel/cue_" + variant),
                SoundSource.PLAYERS, RandomSource.create(0));
        stream = new Rac1PcmStream(pcm, sampleRate);
        volume = gain;
        pitch = 1;
        relative = true;
        looping = false;
        attenuation = Attenuation.NONE;
    }

    @Override public WeighedSoundEvents resolve(SoundManager manager) {
        // The sound comes only from the verified transition package.
        sound = new Sound(location, ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE,
                true, false, 16);
        return new WeighedSoundEvents(location, null);
    }

    @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound selected,
                                                               boolean loop) {
        return reserved;
    }

    void play(SoundManager manager, StorySceneAudio mix) {
        if (!mix.play(manager, this, reserved, stream)) close();
    }

    @Override public void tick() {}
    @Override public boolean isStopped() { return stopped; }
    @Override public boolean canPlaySound() { return !stopped; }

    @Override public void close() {
        stopped = true;
        reserved.cancel(false);
        stream.close();
    }
}
