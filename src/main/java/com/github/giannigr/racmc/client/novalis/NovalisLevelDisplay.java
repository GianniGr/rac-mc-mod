package com.github.giannigr.racmc.client.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.novalis.NovalisLevelImporter;
import com.github.giannigr.racmc.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.client.RacMcClient;
import com.github.giannigr.racmc.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import com.github.giannigr.racmc.iso.Rac1MediaManager;
import com.github.giannigr.racmc.novalis.NovalisLevel;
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
import org.joml.Matrix4d;

/** Original Level 01 is presentation for the exterior dimension only. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class NovalisLevelDisplay {
    public enum Status { STALE, PREPARING, READY, UNAVAILABLE }

    private static final NovalisLevelLoad<NovalisLevelScene> LOAD = new NovalisLevelLoad<>();
    private static NovalisLevelRender render;

    private NovalisLevelDisplay() {}

    /** Client-thread presentation status for the exact arrival level and accepted disc generation. */
    public static Status status(ClientLevel target, long generation) {
        var client = Minecraft.getInstance();
        var media = RacMcClient.media();
        if (target == null || client.level != target || !target.dimension().equals(NovalisLevel.LEVEL)
                || !mediaAvailable(media) || generation != media.generation()) {
            return Status.STALE;
        }
        return LOAD.status(target, generation);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        ClientLevel level = Minecraft.getInstance().level;
        var media = RacMcClient.media();
        if (level == null || !level.dimension().equals(NovalisLevel.LEVEL) || !mediaAvailable(media)) {
            retire();
            return;
        }
        long generation = media.generation();
        if (!LOAD.matches(level, generation)) {
            retire();
            media.configuredPath().ifPresent(path ->
                    LOAD.start(level, generation, () -> prepare(media, path, generation)));
        }
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        boolean opaque = event.getStage() == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS;
        if (!opaque && event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        ClientLevel level = Minecraft.getInstance().level;
        var media = RacMcClient.media();
        long generation = media.generation();
        if (!current(level, media, generation)) {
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
                    render = new NovalisLevelRender(scene);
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
                        NovalisLevelPadAppearance.cover(level, event.getLevelRenderer(), render.originalPadBounds());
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
                LogUtils.getLogger().warn("Novalis level visuals are unavailable ({}).", cause.getClass().getSimpleName());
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
        try {
            releaseRender();
        } finally {
            LOAD.close();
        }
    }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
    public static final class Resources {
        private Resources() {}

        @SubscribeEvent public static void shaders(RegisterShadersEvent event) {
            NovalisLevelShader.register(event);
        }

        @SubscribeEvent public static void models(ModelEvent.ModifyBakingResult event) {
            NovalisLevelPadAppearance.bake(event);
        }

        @SubscribeEvent public static void reload(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener((ResourceManagerReloadListener) resources -> retire());
        }
    }

    private static boolean current(ClientLevel level, Rac1MediaManager media, long generation) {
        return LOAD.matches(level, generation) && mediaAvailable(media) && generation == media.generation();
    }

    private static boolean mediaAvailable(Rac1MediaManager media) {
        return media.isReady() && !media.isChecking();
    }

    private static NovalisLevelScene prepare(Rac1MediaManager media, Path path, long generation) throws Exception {
        for (var profile : Rac1DiscCatalog.supported().profiles()) {
            Rac1MediaLease lease;
            try {
                lease = media.lease(path, Rac1DiscIdentity.key(profile.revision(), profile));
            } catch (IOException mismatch) {
                continue;
            }
            try (lease) {
                if (lease.generation() != generation) {
                    throw new IOException("Novalis selection changed.");
                }
                var art = NovalisLevelImporter.load(lease);
                if (art.generation() != generation) {
                    throw new IOException("Novalis scene generation changed.");
                }
                var scene = NovalisLevelScene.prepare(art, sourceToWorld(), NovalisLevel.BLOCKS_PER_SOURCE_UNIT);
                lease.checkValid();
                return scene;
            }
        }
        throw new IOException("The current selection has no verified Novalis lease.");
    }

    static Matrix4d sourceToWorld() {
        double scale = NovalisLevel.BLOCKS_PER_SOURCE_UNIT;
        var origin = NovalisLevel.sourceToWorld(0, 0, 0);
        var x = NovalisLevel.sourceToWorldDirection(scale, 0, 0);
        var y = NovalisLevel.sourceToWorldDirection(0, scale, 0);
        var z = NovalisLevel.sourceToWorldDirection(0, 0, scale);
        return new Matrix4d(x.x, x.y, x.z, 0, y.x, y.y, y.z, 0, z.x, z.y, z.z, 0,
                origin.x, origin.y, origin.z, 1);
    }

    private static void retire() {
        LOAD.invalidate();
        releaseRender();
    }

    private static void releaseRender() {
        try (var retired = render) {
            render = null;
            NovalisLevelPadAppearance.clearCoverage();
        }
    }
}
