package com.github.giannigr.racmc.presentation.client.audio;

import com.github.giannigr.racmc.presentation.client.audio.mixin.MusicChannelAccess;
import com.github.giannigr.racmc.presentation.client.audio.mixin.MusicManagerAccess;
import com.github.giannigr.racmc.presentation.client.audio.mixin.MusicSoundEngineAccess;
import com.github.giannigr.racmc.presentation.client.audio.mixin.MusicSoundManagerAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.ChannelAccess.ChannelHandle;
import net.minecraft.client.sounds.MusicManager;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.client.event.SelectMusicEvent;

/**
 * Client-thread seam for a local soundtrack. Only its exact admitted stream and the
 * situational track selected by this MusicManager participate in a handoff.
 */
public final class OriginalMusicHandoff {
    private MusicManager owner;
    private SoundInstance fallback;
    private ChannelHandle fallbackChannel;

    public void play(Minecraft client, OriginalMusicSound sound) {
        sound.reserve();
        SoundManager sounds = client.getSoundManager();
        sounds.play(sound);
        if (!sound.active()) {
            sound.stop();
            return;
        }

        var music = client.getMusicManager();
        withdrawDefault(sounds, (MusicManagerAccess) music);
        owner = music;
        fallback = null;
        fallbackChannel = null;
        // The old handle's release and the new attachment share the same audio executor.
        sound.attachReserved();
    }

    /** Call after retiring any out-of-scope original voices, before returning default selection. */
    public void select(Minecraft client, SelectMusicEvent event, boolean originalReserved) {
        refresh(client);
        if (originalReserved || owner != null && muted(client)) event.setMusic(null);
    }

    /** Also tick while paused: category or master changes can precede the next MusicManager tick. */
    public void refresh(Minecraft client) {
        if (owner == null) return;
        if (owner != client.getMusicManager()) {
            reset();
            return;
        }
        var music = (MusicManagerAccess) owner;
        var current = music.racmc$currentMusic();
        if (fallback != null && current != fallback) {
            // A naturally replaced song is the manager's business again.
            reset();
            return;
        }
        if (current == null) return;
        fallback = current;
        var sounds = client.getSoundManager();
        var channel = channel(sounds, current);
        if (channel != null) fallbackChannel = channel;
        // NeoForge can remove just the channel mapping on category-zero and still report active.
        if (muted(client) || sounds.isActive(current) && channel == null) {
            withdrawDefault(sounds, music);
            fallback = null;
            fallbackChannel = null;
        }
    }

    /** Disconnect retires the handoff's observation, not an ordinary default song. */
    public void reset() {
        owner = null;
        fallback = null;
        fallbackChannel = null;
    }

    private static boolean muted(Minecraft client) {
        return client.options.getSoundSourceVolume(SoundSource.MUSIC) <= 0
                || client.options.getSoundSourceVolume(SoundSource.MASTER) <= 0;
    }

    private void withdrawDefault(SoundManager sounds, MusicManagerAccess music) {
        var current = music.racmc$currentMusic();
        if (current != null) retire(sounds, current, current == fallback ? fallbackChannel : null);
        music.racmc$setCurrentMusic(null);
        music.racmc$setNextSongDelay(0);
    }

    static ChannelHandle channel(SoundManager manager, SoundInstance sound) {
        return engine(manager).racmc$musicChannels().get(sound);
    }

    static void retire(SoundManager manager, SoundInstance sound, ChannelHandle previouslyOwned) {
        var engine = engine(manager);
        var registered = engine.racmc$musicChannels().remove(sound);
        var handle = registered != null ? registered : previouslyOwned;
        engine.racmc$musicDeleteTimes().remove(sound);
        engine.racmc$musicBySource().remove(sound.getSource(), sound);
        engine.racmc$tickingMusic().remove(sound);
        if (handle == null) return;

        var channels = (MusicChannelAccess) engine.racmc$channelAccess();
        channels.racmc$audioExecutor().execute(() -> {
            // A native EOF or engine reset may already have released it. Never touch a reused channel.
            if (channels.racmc$ownedChannels().remove(handle)) handle.release();
        });
    }

    private static MusicSoundEngineAccess engine(SoundManager manager) {
        return (MusicSoundEngineAccess) ((MusicSoundManagerAccess) manager).racmc$soundEngine();
    }
}
