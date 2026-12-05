package com.github.giannigr.racmc.presentation.client.gold;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.sound.Rac1PcmStream;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.games.rac1.audio.Rac1GoldBoltCue;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.GameShuttingDownEvent;

/** Collector-local, staged-only audio. The scene owner admits events and owns gameplay lifetime. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class Rac1GoldBoltAudio {
    private static final long NANOS_PER_TICK = 50_000_000;
    private static final int RATE = Rac1GoldBoltCue.RATE;
    private static final int WINDOW_TICKS = Rac1GoldBoltCue.WINDOW_TICKS;
    private static final ResourceLocation SOUND = ResourceLocation.fromNamespaceAndPath(
            RacMcConstants.MOD_ID, "gold_bolt_scene");

    private static Scene active;
    private static Job pending;
    private static LocalSound playing;
    private static Long lastToken;

    record Context(Object world, Object player, Path path, String key, long generation) {}

    record Scene(long token, int ageTicks, long receivedNanos, Context context) {
        int cursor(long now) {
            long elapsed = now - receivedNanos;
            if (ageTicks < 0 || ageTicks >= WINDOW_TICKS || elapsed < 0
                    || elapsed >= (WINDOW_TICKS - ageTicks) * NANOS_PER_TICK) return -1;
            return ageTicks * (RATE / 20) + (int) (elapsed * RATE / 1_000_000_000L);
        }

        boolean admits(Scene jobOwner, Context current, long now) {
            return this == jobOwner && context.equals(current) && cursor(now) >= 0;
        }
    }

    private record Job(Scene owner, CompletableFuture<byte[]> result) {}

    private Rac1GoldBoltAudio() {}

    /**
     * Client main thread only. Call once for the authenticated, accepted staged event;
     * the token must uniquely identify that local scene, even after it has ended.
     */
    public static void startForScene(long sceneToken, int ageTicks, long cueSeed, long receivedNanos) {
        if (lastToken != null && lastToken == sceneToken) return;
        lastToken = sceneToken;
        var mc = Minecraft.getInstance();
        var media = RacMcClient.media();
        var context = context(mc, media);
        if (context == null || active != null || pending != null) return;
        var scene = new Scene(sceneToken, ageTicks, receivedNanos, context);
        if (scene.cursor(System.nanoTime()) < 0) return;
        active = scene;
        // One CPU-bound job at a time; even a cancelled scene's worker occupies
        // the slot until it returns. There is no queue or automatic retry.
        var result = CompletableFuture.supplyAsync(() -> importMix(media, context, cueSeed), task -> {
            var thread = new Thread(task, "racmc-gold-bolt-audio");
            thread.setDaemon(true);
            thread.start();
        });
        pending = new Job(scene, result);
    }

    /** Client main thread only. An obsolete stop cannot cancel another scene. */
    public static void stopForScene(long sceneToken) {
        if (active != null && active.token == sceneToken) stop(Minecraft.getInstance());
    }

    private static byte[] importMix(Rac1MediaManager media, Context context, long seed) {
        try (var lease = media.lease(context.path, context.key)) {
            if (lease.generation() != context.generation) throw new IOException("Stale Gold Bolt audio media");
            byte[] pcm = Rac1GoldBoltCue.read(lease).mix(seed);
            lease.checkValid();
            return pcm;
        } catch (Exception failure) {
            throw new CompletionException(failure);
        }
    }

    private static Context context(Minecraft mc, Rac1MediaManager media) {
        if (mc.level == null || mc.player == null || !mc.player.isAlive() || mc.player.isSpectator()
                || !mc.isWindowActive() || mc.isPaused() || !media.isReady() || media.isChecking()) return null;
        var assets = RacMcClient.assets();
        var cache = assets.isReady() ? assets.content().orElse(null) : null;
        var path = media.configuredPath().orElse(null);
        return cache == null || path == null ? null
                : new Context(mc.level, mc.player, path, cache.discKey(), media.generation());
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if (active == null && pending == null) return;
        var mc = Minecraft.getInstance();
        var media = RacMcClient.media();
        long now = System.nanoTime();
        Context current = active == null ? null : context(mc, media);
        if (active != null && (!active.admits(active, current, now)
                || playing != null && !mc.getSoundManager().isActive(playing))) stop(mc);

        if (pending == null || !pending.result.isDone()) return;
        Job job = pending;
        pending = null;
        if (active == null || !active.admits(job.owner, current, now)) return;
        try {
            byte[] pcm = job.result.join();
            if (active.cursor(now) >= pcm.length / 2) {
                stop(mc);
                return;
            }
            playing = new LocalSound(active, pcm, media);
            mc.getSoundManager().play(playing);
        } catch (CompletionException failure) {
            RacMcMod.LOGGER.debug("Gold Bolt original audio unavailable");
            stop(mc);
        }
    }

    private static void stop(Minecraft mc) {
        active = null;
        if (playing == null) return;
        playing.close();
        mc.getSoundManager().stop(playing);
        playing = null;
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        stop(Minecraft.getInstance());
    }

    @SubscribeEvent public static void shutdown(GameShuttingDownEvent event) {
        stop(Minecraft.getInstance());
    }

    /** Reuses the native PCM stream, selecting the late cursor when Minecraft attaches it. */
    private static final class LocalSound extends AbstractSoundInstance {
        private final Scene scene;
        private final Rac1MediaManager media;
        private byte[] unclaimed;
        private Rac1PcmStream stream;

        LocalSound(Scene scene, byte[] pcm, Rac1MediaManager media) {
            super(SOUND, SoundSource.BLOCKS, RandomSource.create(0));
            this.scene = scene;
            this.media = media;
            unclaimed = pcm;
            relative = true;
            attenuation = Attenuation.NONE;
        }

        @Override public WeighedSoundEvents resolve(SoundManager manager) {
            sound = new Sound(location, ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE, true, false, 1);
            return new WeighedSoundEvents(location, null);
        }

        @Override public synchronized CompletableFuture<AudioStream> getStream(
                SoundBufferLibrary buffers, Sound selected, boolean loop) {
            int cursor = scene.cursor(System.nanoTime());
            if (unclaimed == null || cursor < 0 || cursor >= unclaimed.length / 2
                    || media.generation() != scene.context.generation || !media.isReady() || media.isChecking()) {
                unclaimed = null;
                return CompletableFuture.completedFuture(new Rac1PcmStream(new byte[0], RATE));
            }
            stream = new Rac1PcmStream(unclaimed, RATE, cursor);
            unclaimed = null;
            return CompletableFuture.completedFuture(stream);
        }

        synchronized void close() {
            unclaimed = null;
            if (stream != null) stream.close();
            stream = null;
        }
    }
}
