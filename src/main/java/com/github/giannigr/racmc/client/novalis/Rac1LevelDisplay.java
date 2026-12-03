package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.level.NovalisCrankArt;
import com.github.giannigr.racmc.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.asset.level.Rac1LevelImporter;
import com.github.giannigr.racmc.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.client.RacMcClient;
import com.github.giannigr.racmc.client.novalis.NovalisLevelDisplay.Status;
import com.github.giannigr.racmc.client.render.Rac1WrenchItemRenderer;
import com.github.giannigr.racmc.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import com.github.giannigr.racmc.iso.Rac1MediaManager;
import com.github.giannigr.racmc.sound.NovalisCrankAudio;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.GameShuttingDownEvent;

/** Owns the one original exterior scene for the exact attached client level and verified selection. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class Rac1LevelDisplay {
    private static final NovalisLevelLoad<NovalisLevelScene> LOAD = new NovalisLevelLoad<>();
    private static NovalisLevelRender render;

    private Rac1LevelDisplay() {}

    private static Rac1LevelPresentation presentation(ClientLevel level) {
        if (level == null) {
            return null;
        }
        var dimension = level.dimension();
        if (dimension.equals(NovalisLevelDisplay.PRESENTATION.dimension())) {
            return NovalisLevelDisplay.PRESENTATION;
        }
        if (dimension.equals(KerwanLevelPresentation.PROFILE.dimension())) {
            return KerwanLevelPresentation.PROFILE;
        }
        return dimension.equals(RilgarLevelPresentation.PROFILE.dimension()) ? RilgarLevelPresentation.PROFILE : null;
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
        ClientLevel level = Minecraft.getInstance().level;
        var media = RacMcClient.media();
        var presentation = presentation(level);
        if (presentation == null || !mediaAvailable(media)) {
            retire();
            return;
        }
        long generation = media.generation();
        if (!LOAD.matches(level, generation)) {
            retire();
            media.configuredPath().ifPresent(path ->
                    LOAD.start(level, generation, () -> prepare(presentation, media, path, generation)));
        }
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (LOAD.isClosed()) {
            return;
        }
        boolean opaque = event.getStage() == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS;
        if (!opaque && event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        ClientLevel level = Minecraft.getInstance().level;
        var media = RacMcClient.media();
        long generation = media.generation();
        var presentation = presentation(level);
        if (presentation == null || !current(level, media, generation)) {
            retire();
            return;
        }
        if (LOAD.status(level, generation) == Status.UNAVAILABLE) {
            return;
        }
        var shader = NovalisLevelShader.program();
        if (shader == null) {
            LOAD.unavailable(level, generation);
            releaseRender();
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
                    if (render.draw(event, shader, !opaque) && current(level, media, generation)) {
                        LOAD.opaqueDrawn(level, generation);
                        var renderer = event.getLevelRenderer();
                        presentation.hooks().opaqueDrawn(level, renderer, render);
                        NovalisTerrainAppearance.cover(level, renderer, presentation.nativeArtBounds());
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
        retire();
    }

    @SubscribeEvent
    public static void shutdown(GameShuttingDownEvent event) {
        if (LOAD.isClosed()) {
            return;
        }
        try {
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
                event.registerReloadListener((ResourceManagerReloadListener) resources -> retire());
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
        for (var profile : Rac1DiscCatalog.supported().profiles()) {
            Rac1MediaLease lease;
            try {
                lease = media.lease(path, Rac1DiscIdentity.key(profile.revision(), profile));
            } catch (IOException mismatch) {
                continue;
            }
            try (lease) {
                if (lease.generation() != generation) {
                    throw new IOException("Level selection changed.");
                }
                var novalis = presentation.artLevel() == Rac1ArtLevel.NOVALIS
                        ? Rac1LevelImporter.loadNovalisVisit(lease) : null;
                var art = novalis == null ? Rac1LevelImporter.load(lease, presentation.artLevel()) : novalis.level();
                if (art.level() != presentation.artLevel() || art.revision() != lease.revision()
                        || art.generation() != generation) {
                    throw new IOException("Level scene identity does not match the request.");
                }
                var scene = NovalisLevelScene.prepare(presentation.hooks().selectArt(art), presentation.sourceToWorld(),
                        presentation.blocksPerUnit(), presentation.hooks(), novalis == null ? null : novalis.cranks(),
                        novalis == null ? null : novalis.cues());
                lease.checkValid();
                return scene;
            }
        }
        throw new IOException("The current selection has no verified level lease.");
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
