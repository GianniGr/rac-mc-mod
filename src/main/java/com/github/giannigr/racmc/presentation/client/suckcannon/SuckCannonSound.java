package com.github.giannigr.racmc.presentation.client.suckcannon;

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

final class SuckCannonSound extends AbstractSoundInstance implements TickableSoundInstance {
    private final Rac1PcmStream stream;
    private boolean closed;

    SuckCannonSound(Rac1AudioCatalog.Clip clip, Vec3 point) {
        super(ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "suck_cannon"),
                SoundSource.PLAYERS, RandomSource.create());
        move(point);
        volume = clip.gain();
        pitch = 1;
        looping = clip.repeat();
        stream = new Rac1PcmStream(clip.pcm(), clip.rate(), clip.loopStart(), clip.loopEnd());
    }

    void move(Vec3 point) {
        x = point.x;
        y = point.y;
        z = point.z;
    }

    void close() {
        closed = true;
        stream.close();
    }

    @Override public WeighedSoundEvents resolve(SoundManager manager) {
        sound = new Sound(location, ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE, true, false, 32);
        return new WeighedSoundEvents(location, null);
    }

    @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound clip, boolean loop) {
        return CompletableFuture.completedFuture(stream);
    }

    @Override public boolean isStopped() { return closed; }
    @Override public void tick() { }
}
