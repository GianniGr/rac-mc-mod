package com.github.giannigr.racmc.presentation.client.drone;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.presentation.client.sound.Rac1PcmStream;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import javax.sound.sampled.AudioFormat;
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
import net.minecraft.world.phys.Vec3;

final class DroneVoice extends AbstractSoundInstance implements TickableSoundInstance, AudioStream {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "drone_device");
    private final Rac1PcmStream pcm;
    private volatile boolean stopped;

    DroneVoice(Rac1AudioCatalog.Clip clip, Vec3 point) {
        super(ID, SoundSource.PLAYERS, RandomSource.create());
        x = point.x;
        y = point.y;
        z = point.z;
        volume = clip.gain();
        pitch = 1;
        // Class 479's cues are one-shots. The finite constructor takes the full decoded sample count as its end.
        pcm = new Rac1PcmStream(clip.pcm(), clip.rate());
    }

    @Override public void close() {
        stopped = true;
        pcm.close();
    }

    @Override public WeighedSoundEvents resolve(SoundManager manager) {
        sound = new Sound(ID, ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE, true, false, 32);
        return new WeighedSoundEvents(ID, null);
    }

    @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound sound, boolean loop) {
        return CompletableFuture.completedFuture(this);
    }

    @Override public AudioFormat getFormat() { return pcm.getFormat(); }

    @Override public ByteBuffer read(int size) {
        if (stopped) return null;
        var buffer = pcm.read(size);
        // Leave queued audio playing; null prevents OpenAL from enqueuing a zero-length buffer.
        return buffer.hasRemaining() ? buffer : null;
    }

    @Override public boolean canPlaySound() { return !stopped; }
    @Override public void tick() {}
    @Override public boolean isStopped() { return stopped; }
}
