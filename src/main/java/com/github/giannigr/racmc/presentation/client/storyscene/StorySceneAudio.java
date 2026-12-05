package com.github.giannigr.racmc.presentation.client.storyscene;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.presentation.client.audio.mixin.MusicSoundEngineAccess;
import com.github.giannigr.racmc.presentation.client.audio.mixin.MusicSoundManagerAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundManager;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.sound.PlayStreamingSourceEvent;
import net.neoforged.neoforge.client.event.sound.SoundEngineLoadEvent;

/** Client-owned cinematic mix. Only exact sound instances admitted by its owner bypass it. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class StorySceneAudio implements AutoCloseable {
    private static final AtomicLong ENGINE_GENERATION = new AtomicLong();
    private static volatile StorySceneAudio owner;
    private final long generation = ENGINE_GENERATION.get();
    private final Runnable refreshChannels;
    private volatile List<SoundInstance> cues = List.of();

    private StorySceneAudio(Runnable refreshChannels) {
        this.refreshChannels = refreshChannels;
    }

    public static StorySceneAudio acquire(SoundManager manager) {
        var channels = engine(manager).racmc$channelAccess();
        return acquire(() -> channels.executeOnChannels(stream ->
                stream.forEach(channel -> ((StorySceneChannel) channel).racmc$refreshStoryGain())));
    }

    static StorySceneAudio acquire(Runnable refreshChannels) {
        if (owner != null && owner.current()) throw new IllegalStateException("A story scene already owns the mix");
        var acquired = new StorySceneAudio(refreshChannels);
        owner = acquired;
        try {
            refreshChannels.run();
            return acquired;
        } catch (RuntimeException failure) {
            owner = null;
            throw failure;
        }
    }

    static MusicSoundEngineAccess engine(SoundManager manager) {
        return (MusicSoundEngineAccess) ((MusicSoundManagerAccess) manager).racmc$soundEngine();
    }

    public boolean current() {
        return owner == this && generation == ENGINE_GENERATION.get();
    }

    void admit(SoundInstance cue) {
        if (!current() || owns(cue)) throw new IllegalStateException("Cinematic cue cannot be admitted");
        var updated = new ArrayList<>(cues);
        updated.add(cue);
        cues = List.copyOf(updated);
    }

    public boolean play(SoundManager manager, SoundInstance cue, CompletableFuture<AudioStream> reserved,
                        AudioStream stream) {
        admit(cue);
        return start(manager, cue, reserved, stream);
    }

    static boolean start(SoundManager manager, SoundInstance cue, CompletableFuture<AudioStream> reserved,
                         AudioStream stream) {
        manager.play(cue);
        var handle = engine(manager).racmc$musicChannels().get(cue);
        if (handle == null) return false;
        // Tag the channel before the asynchronous stream can attach. A late start stays silent.
        handle.execute(channel -> ((StorySceneChannel) channel).racmc$bindCinematicCue(cue, false));
        reserved.complete(stream);
        return true;
    }

    static boolean admits(StorySceneVoice voice) {
        var mix = owner;
        return mix != null && mix.current() && mix.owns(voice) && !voice.isStopped();
    }

    private boolean owns(Object cue) {
        for (var candidate : cues) {
            if (candidate == cue) return true;
        }
        return false;
    }

    /** Called on the sound executor, including for newly created or rebalanced channels. */
    public static float effectiveGain(float requested, Object cue) {
        var mix = owner;
        boolean current = mix != null && mix.generation == ENGINE_GENERATION.get();
        if (cue == null) return current ? 0 : requested;
        return current && mix.owns(cue) && !(cue instanceof TickableSoundInstance sound && sound.isStopped())
                ? requested : 0;
    }

    @Override public void close() {
        if (owner != this) return;
        owner = null;
        cues = List.of();
        // Queued commands recalculate the current mix; an old restoration cannot unmute a new owner.
        refreshChannels.run();
    }

    @SubscribeEvent public static void reload(SoundEngineLoadEvent event) {
        ENGINE_GENERATION.incrementAndGet();
    }

    @SubscribeEvent public static void started(PlayStreamingSourceEvent event) {
        var sound = event.getSound();
        if (sound instanceof StorySceneVoice voice) {
            voice.attached(event.getChannel());
        } else {
            var mix = owner;
            if (mix != null && mix.current() && mix.owns(sound)) {
                ((StorySceneChannel) event.getChannel()).racmc$bindCinematicCue(sound, true);
            }
        }
    }
}
