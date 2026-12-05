package com.github.giannigr.racmc.presentation.client.ryno;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.presentation.client.sound.Rac1PcmStream;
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
import net.minecraft.world.phys.Vec3;

final class RynoSound extends AbstractSoundInstance implements TickableSoundInstance {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "ryno");
    private final Rac1PcmStream stream;
    private boolean closed;

    RynoSound(Rac1AudioCatalog.Clip clip, Vec3 point, float pitch, int delay240) {
        super(ID, SoundSource.PLAYERS, RandomSource.create());
        x = point.x;
        y = point.y;
        z = point.z;
        volume = clip.gain();
        this.pitch = pitch;
        byte[] pcm = clip.pcm();
        if (delay240 > 0) {
            int silence = Math.round(delay240 * clip.rate() * pitch / 240) * 2;
            byte[] padded = new byte[silence + pcm.length];
            System.arraycopy(pcm, 0, padded, silence, pcm.length);
            pcm = padded;
        }
        stream = new Rac1PcmStream(pcm, clip.rate());
    }

    @Override public WeighedSoundEvents resolve(SoundManager manager) {
        sound = new Sound(ID, ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE, true, false, 40);
        return new WeighedSoundEvents(ID, null);
    }

    @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound selected, boolean loop) {
        return CompletableFuture.completedFuture(stream);
    }

    @Override public void tick() {}
    @Override public boolean isStopped() { return closed; }

    void close() {
        closed = true;
        stream.close();
    }
}
