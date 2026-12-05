package com.github.giannigr.racmc.presentation.audio.level;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.audio.OriginalMusicHandoff;
import com.github.giannigr.racmc.presentation.client.shiptravel.ShipTravelScreen;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import com.github.giannigr.racmc.levels.loading.LevelLoader;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Data;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.loading.LevelLoader.MediaMatch;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Slice;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.SelectMusicEvent;
import net.neoforged.neoforge.client.event.sound.SoundEngineLoadEvent;
import net.neoforged.neoforge.event.GameShuttingDownEvent;

/** Exterior-only local audio. All route and sound-manager decisions run on the client thread. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class NovalisMusicClient {
    private static final long CHECK_INTERVAL = TimeUnit.SECONDS.toNanos(5);
    private static final AtomicLong ENGINE_GENERATION = new AtomicLong();
    private static final OriginalMusicHandoff HANDOFF = new OriginalMusicHandoff();
    private static Visit visit;
    private static Job job;
    private static boolean closed;

    private enum ScoreSource {
        NOVALIS(Rac1ArtLevel.NOVALIS, NovalisMusicSound.ID),
        KERWAN(Rac1ArtLevel.KERWAN, "kerwan_music"),
        ARIDIA(Rac1ArtLevel.ARIDIA, "aridia_music"),
        RILGAR(Rac1ArtLevel.RILGAR_RACE_COURSE, "rilgar_music");

        private static final Map<ResourceKey<Level>, ScoreSource> EXTERIORS = Map.of(
                NovalisLevel.LEVEL, NOVALIS, KerwanLevel.LEVEL, KERWAN,
                AridiaLevel.KEY, ARIDIA, RilgarRaceCourse.LEVEL, RILGAR);

        final Rac1ArtLevel artLevel;
        final ResourceLocation soundId;

        ScoreSource(Rac1ArtLevel artLevel, String soundPath) {
            this(artLevel, ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, soundPath));
        }

        ScoreSource(Rac1ArtLevel artLevel, ResourceLocation soundId) {
            this.artLevel = artLevel;
            this.soundId = soundId;
        }
    }

    record Scope(Object level, Object player, ResourceKey<Level> dimension) {
        static Scope exterior(Object level, Object player, ResourceKey<Level> dimension, boolean playerReady) {
            return level != null && player != null && playerReady && dimension != null
                    && ScoreSource.EXTERIORS.containsKey(dimension) ? new Scope(level, player, dimension) : null;
        }

        boolean matches(Scope current) {
            return current != null && level == current.level && player == current.player
                    && dimension.equals(current.dimension);
        }

        private ScoreSource scoreSource() {
            return ScoreSource.EXTERIORS.get(dimension);
        }

        ResourceLocation soundId() {
            return scoreSource().soundId;
        }
    }

    static final class Selection {
        final Path path;
        final long generation;
        volatile boolean retired;

        Selection(Path path, long generation) {
            this.path = path;
            this.generation = generation;
        }

        boolean current(Rac1MediaManager media) {
            return !retired && media.generation() == generation && media.isReady() && !media.isChecking();
        }

        boolean admits(Selection owner, Rac1MediaManager media) {
            return this == owner && current(media);
        }
    }

    private static final class Visit {
        final Scope scope;
        boolean opening = true;
        Selection selection;
        String discKey;
        int previousTrack;
        NovalisMusicPlayback playback;
        NovalisMusicRoute route;
        NovalisDryAmbiencePlayback ambience;
        boolean unavailable;
        long nextCheck;
        long engineGeneration = ENGINE_GENERATION.get();
        boolean blocked;
        long activeNanos;
        long previousNanos;
        boolean paused;

        Visit(Scope scope) {
            this.scope = scope;
        }

        void advanceClock(boolean isPaused) {
            long now = System.nanoTime();
            if (previousNanos != 0 && !paused && !isPaused) activeNanos += now - previousNanos;
            previousNanos = now;
            paused = isPaused;
        }

        void suspend() {
            if (playback != null) playback.suspend();
            if (route != null) route.reset();
        }

        void retireSelection() {
            if (selection == null) return;
            selection.retired = true;
            if (job != null && job.owner == selection) job.worker.interrupt();
            if (playback != null) previousTrack = playback.currentTrack();
            suspend();
            if (ambience != null) ambience.suspend();
            route = null;
            playback = null;
            ambience = null;
            selection = null;
            unavailable = false;
        }
    }

    private record Prepared(String key, NovalisMusicScore score, List<NovalisDryAmbience.Emitter> ambience) {}
    private record Job(Selection owner, Thread worker, CompletableFuture<Prepared> result) {}

    private NovalisMusicClient() {}

    @SubscribeEvent public static void onTick(ClientTickEvent.Post event) {
        if (closed) return;
        Minecraft mc = Minecraft.getInstance();
        Rac1MediaManager media = RacMcClient.media();
        Scope scope = scope(mc);
        reconcilePlayback(mc, media, scope);
        HANDOFF.refresh(mc);
        if (scope != null && visit == null) {
            visit = new Visit(scope);
            visit.blocked = !mayPlay(mc);
        }
        if (visit != null) {
            visit.advanceClock(mc.isPaused());
            if (visit.selection == null && media.isReady() && !media.isChecking()) {
                media.configuredPath().ifPresent(path -> visit.selection = new Selection(path, media.generation()));
            }
        }

        poll(mc, media);
        if (visit == null || visit.selection == null || visit.unavailable) return;
        if (job == null && (visit.playback == null || System.nanoTime() - visit.nextCheck >= 0)) {
            startJob(media, visit.selection, visit.playback == null ? null : visit.discKey, visit.scope.scoreSource());
        }
        if (visit.playback != null && !visit.blocked && !mc.isPaused()) {
            visit.playback.tick(visit.activeNanos, visit.route.sample(mc.player.position()));
            // A generation change after the playback gate opened must not replay the entry intro.
            visit.opening = false;
        }
        if (visit.ambience != null) {
            if (mc.screen instanceof ShipTravelScreen || mc.options.getSoundSourceVolume(SoundSource.MASTER) <= 0
                    || mc.options.getSoundSourceVolume(SoundSource.AMBIENT) <= 0) {
                visit.ambience.suspend();
            } else if (!mc.isPaused() && mc.gameRenderer.getMainCamera().isInitialized()) {
                visit.ambience.tick(mc.getSoundManager(), mc.gameRenderer.getMainCamera().getPosition(),
                        visit.activeNanos);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void selectMusic(SelectMusicEvent event) {
        if (closed) return;
        var mc = Minecraft.getInstance();
        if (visit != null) reconcilePlayback(mc, RacMcClient.media(), scope(mc));
        HANDOFF.select(mc, event, visit != null && !visit.blocked && visit.playback != null
                && visit.playback.reserved());
    }

    private static void reconcilePlayback(Minecraft mc, Rac1MediaManager media, Scope scope) {
        if (visit == null) return;
        if (!visit.scope.matches(scope)) {
            retireVisit();
            return;
        }
        if (visit.selection != null && !visit.selection.current(media)) visit.retireSelection();
        long engine = ENGINE_GENERATION.get();
        if (visit.engineGeneration != engine) {
            visit.engineGeneration = engine;
            visit.suspend();
            if (visit.ambience != null) visit.ambience.suspend();
        }
        boolean blocked = !mayPlay(mc);
        if (blocked && !visit.blocked) visit.suspend();
        visit.blocked = blocked;
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        retireVisit();
        HANDOFF.reset();
    }

    @SubscribeEvent public static void shutdown(GameShuttingDownEvent event) {
        logout(null);
        closed = true;
        job = null;
    }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
    public static final class SoundReload {
        private SoundReload() {}

        @SubscribeEvent public static void load(SoundEngineLoadEvent event) {
            ENGINE_GENERATION.incrementAndGet();
        }
    }

    private static Scope scope(Minecraft mc) {
        return Scope.exterior(mc.level, mc.player, mc.level == null ? null : mc.level.dimension(),
                !(mc.screen instanceof ReceivingLevelScreen) && mc.player != null && mc.player.isAlive()
                        && !mc.player.isSpectator() && mc.player.level() == mc.level);
    }

    private static boolean mayPlay(Minecraft mc) {
        // The flight screen owns the final black and fade. Preload under it, but wait for playable exterior.
        return mayPlay(mc.screen instanceof ShipTravelScreen, mc.options.getSoundSourceVolume(SoundSource.MUSIC),
                mc.options.getSoundSourceVolume(SoundSource.MASTER));
    }

    static boolean mayPlay(boolean arrivalCovered, float music, float master) {
        return !arrivalCovered && music > 0 && master > 0;
    }

    private static void poll(Minecraft mc, Rac1MediaManager media) {
        if (job == null || !job.result.isDone()) return;
        Job completed = job;
        job = null;
        if (visit == null || visit.selection == null || !visit.selection.admits(completed.owner, media)) return;
        try {
            Prepared prepared = completed.result.join();
            visit.nextCheck = System.nanoTime() + CHECK_INTERVAL;
            if (prepared.score == null) return;
            var score = prepared.score;
            Selection owner = completed.owner;
            int track = prepared.key.equals(visit.discKey) ? visit.previousTrack : score.openingTrack();
            visit.route = new NovalisMusicRoute(score.boxes());
            ResourceLocation soundId = visit.scope.soundId();
            visit.playback = new NovalisMusicPlayback(score, stream -> {
                long engine = ENGINE_GENERATION.get();
                var sound = new NovalisMusicSound(mc.getSoundManager(), soundId, stream,
                        () -> owner.current(media) && engine == ENGINE_GENERATION.get());
                HANDOFF.play(mc, sound);
                return sound;
            }, track, visit.opening);
            if (!prepared.ambience.isEmpty()) visit.ambience = new NovalisDryAmbiencePlayback(prepared.ambience);
            visit.discKey = prepared.key;
        } catch (CompletionException failure) {
            var cause = failure.getCause();
            RacMcMod.LOGGER.warn("Original music for {} unavailable ({})", visit.scope.dimension().location(),
                    cause.getClass().getSimpleName());
            visit.suspend();
            visit.unavailable = true;
        }
    }

    private static void startJob(Rac1MediaManager media, Selection owner, String verifyKey, ScoreSource source) {
        var result = new CompletableFuture<Prepared>();
        Thread worker = new Thread(() -> {
            try {
                result.complete(prepare(media, owner, verifyKey, source));
            } catch (Exception failure) {
                result.completeExceptionally(failure);
            }
        }, "racmc-original-music");
        worker.setDaemon(true);
        job = new Job(owner, worker, result);
        worker.start();
    }

    private static Prepared prepare(Rac1MediaManager media, Selection owner, String verifyKey, ScoreSource scoreSource)
            throws Exception {
        if (!owner.current(media)) throw new IOException("Stale original music selection");
        var match = new MediaMatch(Optional.ofNullable(verifyKey), owner.generation);
        try (var lease = LevelLoader.openRac1(media, owner.path, match)) {
            return LevelLoader.loadLevel(LevelId.rac1(scoreSource.artLevel), Game.RAC1, Slice.CLIENT_AUDIO,
                    lease, match, () -> owner.current(media), source -> {
                        if (verifyKey != null) return Data.of(new Prepared(lease.discKey(), null, List.of()));
                        return Data.of(readScore(source.level(), source.lease()));
                    }).data().value();
        }
    }

    private static Prepared readScore(Rac1ArtLevel level, Rac1MediaLease lease) throws Exception {
        return switch (level) {
            case NOVALIS -> {
                var novalis = NovalisMusicMedia.readVisit(lease);
                yield new Prepared(lease.discKey(), novalis.music(), novalis.ambience());
            }
            case KERWAN -> new Prepared(lease.discKey(), KerwanMusicMedia.read(lease), List.of());
            case ARIDIA -> new Prepared(lease.discKey(), PlanetMusicMedia.ARIDIA.read(lease), List.of());
            case RILGAR_RACE_COURSE -> new Prepared(lease.discKey(), PlanetMusicMedia.RILGAR.read(lease), List.of());
        };
    }

    private static void retireVisit() {
        if (visit == null) return;
        visit.retireSelection();
        visit = null;
    }
}
