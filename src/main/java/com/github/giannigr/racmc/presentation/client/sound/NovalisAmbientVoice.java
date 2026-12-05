package com.github.giannigr.racmc.presentation.client.sound;

import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** A finite positional PCM voice on Minecraft's Ambient sound slider. */
public final class NovalisAmbientVoice implements AutoCloseable {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("racmc", "novalis_ambience");
    private final SoundManager manager;
    private final Rac1PcmSound sound;

    public NovalisAmbientVoice(SoundManager manager, Vec3 point, double range, Rac1AudioCatalog.Clip clip, long seed) {
        this.manager = manager;
        sound = new Rac1PcmSound(ID, seed, point.x, point.y, point.z, clip, false,
                (int) Math.ceil(range), SoundSource.AMBIENT, false, 100);
        manager.play(sound);
    }

    public boolean finished() {
        return sound.reachedResolution() && !manager.isActive(sound);
    }

    @Override public void close() {
        sound.close();
        manager.stop(sound);
    }
}
