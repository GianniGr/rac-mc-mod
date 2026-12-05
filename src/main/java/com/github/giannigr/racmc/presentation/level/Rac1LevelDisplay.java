package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.level.NovalisCrankArt;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelImporter;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.level.NovalisLevelDisplay.Status;
import com.github.giannigr.racmc.presentation.client.render.Rac1WrenchItemRenderer;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorWater;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisWaterVolume;
import com.github.giannigr.racmc.games.rac1.audio.NovalisCrankAudio;
import com.github.giannigr.racmc.levels.loading.LevelLoader;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Data;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.loading.LevelLoader.MediaMatch;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Slice;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import org.jetbrains.annotations.Nullable;

/** Owns the one original exterior scene for the exact attached client level and verified selection. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class Rac1LevelDisplay {
    private static final NovalisLevelLoad<NovalisLevelScene> LOAD = new NovalisLevelLoad<>();
    private static final NovalisReturnPresentation RETURN = new NovalisReturnPresentation();
    private static final Component RETURNING = Component.translatable("screen.racmc.novalis_return.loading");
    private static final Map<ResourceKey<Level>, Rac1LevelPresentation> PRESENTATIONS =
            Stream.of(NovalisLevelDisplay.PRESENTATION, KerwanLevelPresentation.PROFILE,
                    AridiaLevelPresentation.PROFILE, RilgarLevelPresentation.PROFILE)
                    .collect(Collectors.toUnmodifiableMap(Rac1LevelPresentation::dimension, Function.identity()));
    private static NovalisLevelRender render;

    private Rac1LevelDisplay() {}

    private static @Nullable Rac1LevelPresentation presentation(@Nullable ClientLevel level) {
        var profile = level == null ? null : PRESENTATIONS.get(level.dimension());
        return profile != null && profile.hooks().available(level) ? profile : null;
    }

    /** Client-thread presentation status for the exact arrival level and accepted disc generation. */
    public static Status status(ClientLevel target, long generation) {
        if (LOAD.isClosed()) {
            return Status.STALE;
        }
        var client = Minecraft.getInstance();
        var media = RacMcClient.media();
        if (client == null || client.level != target || presentation(target) == null
                || !mediaAvailable(media) || generation != media.generation()) {
            return Status.STALE;
        }
        return LOAD.status(target, generation);
    }

    public static NovalisCrankArt crankArt(ClientLevel level) {
        return crankResourcesCurrent(level) ? render.crankArt() : null;
    }

    public static boolean readyRigidPart(ClientLevel level, long generation, int placement) {
        return render != null && render.ready() && status(level, generation) == Status.READY
                && render.hasAcceptedRigidPart(placement);
    }

    public static NovalisCrankAudio crankAudio(ClientLevel level) {
        return crankResourcesCurrent(level) ? render.crankAudio() : null;
    }

    private static boolean crankResourcesCurrent(ClientLevel level) {
        return level != null && render != null && render.ready()
                && status(level, RacMcClient.media().generation()) == Status.READY;
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        // Minecraft.stop can post shutdown before the enclosing tick reaches its Post event.
        if (LOAD.isClosed()) {
            return;
        }
        var client = Minecraft.getInstance();
        ClientLevel level = client.level;
        var media = RacMcClient.media();
        observeReturn(client, media, System.nanoTime());
        var presentation = presentation(level);
        if (presentation == null || !mediaAvailable(media)) {
            retire();
            return;
        }
        long generation = media.generation();
        if (!LOAD.matches(level, generation)) {
            retire();
            startLoad(level, media, generation, presentation);
        }
    }

    private static void startLoad(ClientLevel level, Rac1MediaManager media, long generation,
                                  Rac1LevelPresentation presentation) {
        var liquid = NovalisExteriorWater.volume(level);
        media.configuredPath().ifPresent(path ->
                LOAD.start(level, generation, () -> prepare(presentation, media, path, generation, liquid)));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onGui(RenderGuiEvent.Post event) {
        if (LOAD.isClosed()) return;
        var client = Minecraft.getInstance();
        var media = RacMcClient.media();
        long now = System.nanoTime();
        observeReturn(client, media, now);
        if (!RETURN.covers(client.level, status(client.level, media.generation()), now)) return;
        var graphics = event.getGuiGraphics();
        var pose = graphics.pose();
        pose.pushPose();
        try {
            pose.translate(0, 0, 500);
            graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), 0xff12151b);
            graphics.drawCenteredString(client.font, RETURNING, graphics.guiWidth() / 2,
                    graphics.guiHeight() / 2 - 4, 0xffeeeeee);
        } finally {
            pose.popPose();
        }
    }

    private static void observeReturn(Minecraft client, Rac1MediaManager media, long now) {
        ClientLevel level = client.level;
        RETURN.observe(client.getConnection(), level, level == null ? null : level.dimension(),
                media.generation(), mediaAvailable(media), now);
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (LOAD.isClosed()) {
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            KerwanReturnAppearance.draw(event);
            return;
        }
        boolean opaque = event.getStage() == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS;
        if (!opaque && event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        var client = Minecraft.getInstance();
        ClientLevel level = client.level;
        var media = RacMcClient.media();
        long generation = media.generation();
        var presentation = presentation(level);
        if (presentation == null || !current(level, media, generation)) {
            retire();
            return;
        }
        var renderer = event.getLevelRenderer();
        if (renderer != client.levelRenderer) return;
        var view = ((NovalisLevelViewAccess) renderer).racmc$novalisViewArea();
        if (view == null || view.getLevelHeightAccessor() != level) return;
        if (LOAD.failed(level, generation)) {
            return;
        }
        var shader = NovalisLevelShader.program();
        if (shader == null) {
            if (LOAD.programMissing(level, generation)) {
                releaseRender();
            }
            return;
        }
        if (LOAD.programRestored(level, generation)) {
            startLoad(level, media, generation, presentation);
            return;
        }
        try {
            if (opaque && render == null) {
                var scene = LOAD.poll(level, generation);
                if (scene != null && current(level, media, generation)) {
                    render = new NovalisLevelRender(scene, presentation.hooks());
                }
            }
            if (render != null) {
                if (opaque) {
                    render.upload();
                }
                if (!current(level, media, generation)) {
                    retire();
                } else if (render.ready()) {
                    if (render.draw(event, shader, !opaque) && opaque && current(level, media, generation)) {
                        LOAD.opaqueDrawn(level, generation);
                        presentation.hooks().opaqueDrawn(level, renderer, render);
                        NovalisTerrainAppearance.cover(level, renderer, presentation.nativeArtBounds());
                    } else if (!opaque && current(level, media, generation)) {
                        render.drawSwingGlints(event, client);
                    }
                }
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            retire();
        } catch (ExecutionException | RuntimeException failure) {
            if (current(level, media, generation)) {
                LOAD.unavailable(level, generation);
                releaseRender();
                var cause = failure instanceof ExecutionException ? failure.getCause() : failure;
                LogUtils.getLogger().warn("Original level visuals for {} are unavailable ({}).",
                        presentation.dimension().location(), cause.getClass().getSimpleName());
            } else {
                retire();
            }
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        RETURN.clear();
        retire();
    }

    @SubscribeEvent
    public static void shutdown(GameShuttingDownEvent event) {
        if (LOAD.isClosed()) {
            return;
        }
        try {
            RETURN.clear();
            LOAD.close();
        } finally {
            releaseRender();
        }
    }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
    public static final class Resources {
        private Resources() {}

        @SubscribeEvent public static void shaders(RegisterShadersEvent event) {
            if (!LOAD.isClosed()) {
                NovalisLevelShader.register(event);
            }
        }

        @SubscribeEvent public static void models(ModelEvent.ModifyBakingResult event) {
            if (!LOAD.isClosed()) {
                NovalisLevelPadAppearance.bake(event);
                NovalisTerrainAppearance.bake(event);
            }
        }

        @SubscribeEvent public static void reload(RegisterClientReloadListenersEvent event) {
            if (!LOAD.isClosed()) {
                event.registerReloadListener((ResourceManagerReloadListener) resources -> logout(null));
            }
        }
    }

    private static boolean current(ClientLevel level, Rac1MediaManager media, long generation) {
        return Minecraft.getInstance().level == level && LOAD.matches(level, generation)
                && mediaAvailable(media) && generation == media.generation();
    }

    private static boolean mediaAvailable(Rac1MediaManager media) {
        return media.isReady() && !media.isChecking();
    }

    static NovalisLevelScene prepare(Rac1LevelPresentation presentation, Rac1MediaManager media,
                                     Path path, long generation) throws Exception {
        return prepare(presentation, media, path, generation, null);
    }

    private static NovalisLevelScene prepare(Rac1LevelPresentation presentation, Rac1MediaManager media,
            Path path, long generation, @Nullable NovalisWaterVolume liquid) throws Exception {
        var match = new MediaMatch(Optional.empty(), generation);
        try (var lease = LevelLoader.openRac1(media, path, match)) {
            return LevelLoader.loadLevel(LevelId.rac1(presentation.artLevel()), Game.RAC1, Slice.CLIENT_ART,
                    lease, match, () -> generation == media.generation() && mediaAvailable(media), source -> {
                        var novalis = source.level() == Rac1ArtLevel.NOVALIS
                                ? Rac1LevelImporter.loadNovalisVisit(source.lease()) : null;
                        var art = novalis == null ? Rac1LevelImporter.load(source.lease(), source.level()) : novalis.level();
                        if (art.level() != source.level() || art.revision() != lease.revision()
                                || art.generation() != generation) {
                            throw new IOException("Level scene identity does not match the request.");
                        }
                        return Data.of(NovalisLevelScene.prepare(presentation.hooks().selectArt(art),
                                presentation.sourceToWorld(), presentation.blocksPerUnit(), presentation.hooks(),
                                novalis == null ? null : novalis.cranks(), novalis == null ? null : novalis.cues(), liquid));
                    }).data().value();
        }
    }

    private static void retire() {
        if (LOAD.isClosed()) {
            return;
        }
        LOAD.invalidate();
        releaseRender();
    }

    private static void releaseRender() {
        try (var retired = render) {
            render = null;
            if (retired != null && retired.crankArt() != null) Rac1WrenchItemRenderer.clearCrankTextures();
            NovalisTerrainAppearance.clearCoverage();
        }
    }
}
