package com.github.giannigr.racmc.presentation.client.sound;

import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** Positional playback over the existing lease-local PCM sound path. */
public final class CrankSound {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("racmc", "crank_mechanism");
    private final Rac1PcmSound sound;
    private final SoundManager manager;
    private final long deadline;

    public CrankSound(SoundManager manager, Rac1AudioCatalog.Clip clip, Vec3 point, boolean sustained) {
        this.manager = manager;
        var metadata = ByteBuffer.wrap(clip.definition()).order(ByteOrder.LITTLE_ENDIAN);
        int range = Math.clamp(Math.round(metadata.getFloat(4) * .75f), 1, 128);
        sound = new Rac1PcmSound(ID, 0, point.x, point.y, point.z, clip, sustained, range,
                SoundSource.BLOCKS, false);
        deadline = sustained ? Long.MAX_VALUE
                : System.nanoTime() + (long) ((2 + clip.loopEnd() / (double) clip.rate()) * 1_000_000_000);
        manager.play(sound);
    }

    public void position(Vec3 point) {
        sound.position(point.x, point.y, point.z);
    }

    public boolean finished() {
        return System.nanoTime() >= deadline || sound.reachedResolution() && !manager.isActive(sound);
    }

    public void close() {
        sound.close();
        manager.stop(sound);
    }
}
