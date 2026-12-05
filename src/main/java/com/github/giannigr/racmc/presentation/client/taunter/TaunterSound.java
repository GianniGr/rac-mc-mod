package com.github.giannigr.racmc.presentation.client.taunter;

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

final class TaunterSound extends AbstractSoundInstance implements TickableSoundInstance {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "taunter");
    private final Rac1PcmStream pcm;
    private boolean stopped;

    TaunterSound(Rac1AudioCatalog.Clip clip, Vec3 position) {
        super(ID, SoundSource.PLAYERS, RandomSource.create());
        move(position);
        volume = clip.gain();
        pcm = new Rac1PcmStream(clip.pcm(), clip.rate());
    }

    void move(Vec3 position) { x = position.x; y = position.y; z = position.z; }
    void close() { stopped = true; pcm.close(); }

    @Override public WeighedSoundEvents resolve(SoundManager manager) {
        sound = new Sound(ID, ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE, true, false, 3);
        return new WeighedSoundEvents(ID, null);
    }

    @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound sound, boolean loop) {
        return CompletableFuture.completedFuture(pcm);
    }

    @Override public void tick() {}
    @Override public boolean isStopped() { return stopped; }
}
