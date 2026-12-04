package com.github.giannigr.racmc.client.storyscene;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.client.audio.mixin.MusicSoundEngineAccess;
import com.github.giannigr.racmc.client.audio.mixin.MusicSoundManagerAccess;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.client.sounds.SoundManager;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.sound.PlayStreamingSourceEvent;
import net.neoforged.neoforge.client.event.sound.SoundEngineLoadEvent;

/** Client-owned temporary mix. Only an exact admitted narration instance bypasses it. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class StorySceneAudio implements AutoCloseable {
    private static final AtomicLong ENGINE_GENERATION = new AtomicLong();
    private static volatile StorySceneAudio owner;
    private final long generation = ENGINE_GENERATION.get();
    private final Runnable refreshChannels;
    private volatile StorySceneVoice voice;

    private StorySceneAudio(Runnable refreshChannels) {
        this.refreshChannels = refreshChannels;
    }

    static StorySceneAudio acquire(SoundManager manager) {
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

    boolean current() {
        return owner == this && generation == ENGINE_GENERATION.get();
    }

    void admit(StorySceneVoice voice) {
        if (!current() || this.voice != null) throw new IllegalStateException("Story scene narration already assigned");
        this.voice = voice;
    }

    static boolean admits(StorySceneVoice voice) {
        var mix = owner;
        return mix != null && mix.current() && mix.voice == voice && !voice.isStopped();
    }

    /** Called on the sound executor, including for newly created or rebalanced channels. */
    public static float effectiveGain(float requested, Object narration) {
        var mix = owner;
        boolean current = mix != null && mix.generation == ENGINE_GENERATION.get();
        if (narration == null) return current ? 0 : requested;
        var voice = current ? mix.voice : null;
        return voice != null && voice == narration && !voice.isStopped() ? requested : 0;
    }

    @Override public void close() {
        if (owner != this) return;
        owner = null;
        voice = null;
        // Queued commands recalculate the current mix; an old restoration cannot unmute a new owner.
        refreshChannels.run();
    }

    @SubscribeEvent public static void reload(SoundEngineLoadEvent event) {
        ENGINE_GENERATION.incrementAndGet();
    }

    @SubscribeEvent public static void started(PlayStreamingSourceEvent event) {
        if (event.getSound() instanceof StorySceneVoice voice) voice.attached(event.getChannel());
    }
}
