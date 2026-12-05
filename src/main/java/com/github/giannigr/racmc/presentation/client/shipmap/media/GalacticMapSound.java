package com.github.giannigr.racmc.presentation.client.shipmap.media;

import com.github.giannigr.racmc.presentation.client.sound.Rac1PcmStream;
import com.github.giannigr.racmc.presentation.client.storyscene.StorySceneAudio;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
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

/** Private relative one-shot, streamed directly through the existing NeoForge PCM path. */
public final class GalacticMapSound extends AbstractSoundInstance implements TickableSoundInstance, AutoCloseable {
    private final Rac1PcmStream stream;
    private CompletableFuture<AudioStream> reserved;
    private volatile boolean stopped;

    public GalacticMapSound(Rac1AudioCatalog.Clip clip) {
        super(ResourceLocation.fromNamespaceAndPath("racmc", "galactic_map_pcm"),
                SoundSource.MASTER, RandomSource.create());
        stream = new Rac1PcmStream(clip.pcm(), clip.rate());
        volume = clip.gain();
        relative = true;
        attenuation = Attenuation.NONE;
    }

    @Override public void tick() {}
    @Override public boolean isStopped() { return stopped; }
    @Override public boolean canPlaySound() { return !stopped; }

    @Override
    public WeighedSoundEvents resolve(SoundManager manager) {
        sound = new Sound(location, ConstantFloat.of(1), ConstantFloat.of(1), 1,
                Sound.Type.FILE, true, false, 0);
        return new WeighedSoundEvents(location, null);
    }

    @Override
    public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound selected, boolean loop) {
        return reserved == null ? CompletableFuture.completedFuture(stream) : reserved;
    }

    public void playCinematic(SoundManager manager, StorySceneAudio mix) {
        reserved = new CompletableFuture<>();
        if (!mix.play(manager, this, reserved, stream)) close();
    }

    @Override
    public void close() {
        stopped = true;
        if (reserved != null) reserved.cancel(false);
        stream.close();
    }
}
