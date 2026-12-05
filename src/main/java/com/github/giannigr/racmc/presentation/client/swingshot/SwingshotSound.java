package com.github.giannigr.racmc.presentation.client.swingshot;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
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

final class SwingshotSound extends AbstractSoundInstance implements TickableSoundInstance {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "swingshot");
    private final long generation;
    private final Rac1PcmStream stream;
    private volatile boolean closed;

    SwingshotSound(Rac1AudioCatalog.Clip clip, Vec3 point, long generation) {
        super(ID, SoundSource.PLAYERS, RandomSource.create());
        this.generation = generation;
        stream = new Rac1PcmStream(clip.pcm(), clip.rate());
        volume = clip.gain();
        x = point.x;
        y = point.y;
        z = point.z;
    }

    @Override public WeighedSoundEvents resolve(SoundManager manager) {
        sound = new Sound(ID, ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE, true, false, 32);
        return new WeighedSoundEvents(ID, null);
    }

    @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound selected,
                                                               boolean loop) {
        if (isStopped()) close();
        return CompletableFuture.completedFuture(stream);
    }

    @Override public void tick() {
        if (isStopped()) close();
    }

    @Override public boolean isStopped() {
        var media = RacMcClient.media();
        return closed || media.generation() != generation || !media.isReady() || media.isChecking();
    }

    void close() {
        closed = true;
        stream.close();
    }
}
