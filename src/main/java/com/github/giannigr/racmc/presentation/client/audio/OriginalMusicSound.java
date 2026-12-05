package com.github.giannigr.racmc.presentation.client.audio;

import com.github.giannigr.racmc.RacMcConstants;
import com.mojang.blaze3d.audio.Channel;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import javax.sound.sampled.AudioFormat;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.ChannelAccess.ChannelHandle;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.sound.PlayStreamingSourceEvent;

/** A one-use, centered Music-category voice backed by an already-prepared local stream. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public class OriginalMusicSound extends AbstractSoundInstance implements TickableSoundInstance {
    private final BooleanSupplier current;
    private final SoundManager manager;
    private final AudioStream stream;
    private final AtomicBoolean closed = new AtomicBoolean();
    private CompletableFuture<AudioStream> reserved;
    private ChannelHandle channel;
    private volatile boolean started;

    public OriginalMusicSound(SoundManager manager, ResourceLocation id, AudioStream source, BooleanSupplier current) {
        super(id, SoundSource.MUSIC, RandomSource.create(0));
        this.manager = manager;
        this.current = current;
        stream = new AudioStream() {
            @Override public AudioFormat getFormat() { return source.getFormat(); }
            @Override public ByteBuffer read(int size) throws IOException {
                if (isStopped()) return null;
                var result = source.read(size);
                return isStopped() ? null : result;
            }
            @Override public void close() throws IOException {
                if (closed.compareAndSet(false, true)) source.close();
            }
        };
        relative = true;
        attenuation = Attenuation.NONE;
    }

    @Override public WeighedSoundEvents resolve(SoundManager manager) {
        sound = new Sound(location, ConstantFloat.of(1), ConstantFloat.of(1), 1,
                Sound.Type.FILE, true, false, 1);
        return new WeighedSoundEvents(location, null);
    }

    @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound selected,
            boolean loop) {
        if (isStopped()) return CompletableFuture.failedFuture(new CancellationException());
        return reserved != null ? reserved : CompletableFuture.completedFuture(stream);
    }

    void reserve() {
        reserved = new CompletableFuture<>();
    }

    void attachReserved() {
        if (isStopped()) stop();
        else reserved.complete(stream);
    }

    /** NeoForge emits this after attachment and play, on the audio thread. */
    @SubscribeEvent public static void streamStarted(PlayStreamingSourceEvent event) {
        if (event.getSound() instanceof OriginalMusicSound sound) sound.attached(event.getChannel());
    }

    private void attached(Channel channel) {
        if (isStopped()) channel.stop();
        else started = channel.playing();
    }

    public boolean started() {
        return started && !isStopped();
    }

    public boolean active() {
        if (isStopped()) return false;
        var registered = OriginalMusicHandoff.channel(manager, this);
        if (registered != null) channel = registered;
        return registered != null && !registered.isStopped();
    }

    public void gain(float gain) {
        volume = gain;
    }

    @Override public void tick() {}

    @Override public boolean isStopped() {
        return closed.get() || !current.getAsBoolean();
    }

    public void stop() {
        try {
            stream.close();
        } catch (IOException ignored) {
            // Still release the native channel if stream closure failed.
        }
        if (reserved != null) reserved.cancel(false);
        OriginalMusicHandoff.retire(manager, this, channel);
        channel = null;
    }
}
