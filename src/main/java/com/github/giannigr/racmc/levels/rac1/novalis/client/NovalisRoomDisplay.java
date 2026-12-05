package com.github.giannigr.racmc.levels.rac1.novalis.client;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomArt;
import com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomImporter;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldRoom;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.slf4j.Logger;

/** Client-only room display. Its state is presentation information and grants no travel permission. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class NovalisRoomDisplay {
    public enum Status { OUTSIDE_ROOM, WAITING_FOR_MEDIA, PREPARING, READY, UNAVAILABLE }

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ThreadPoolExecutor LOADER = new ThreadPoolExecutor(1, 1, 0,
            TimeUnit.SECONDS, new ArrayBlockingQueue<>(1), runnable -> {
                var thread = new Thread(runnable, "racmc-novalis-room");
                thread.setDaemon(true);
                return thread;
            });
    private static ClientLevel visit;
    private static long generation;
    private static Status status = Status.OUTSIDE_ROOM;
    private static Future<NovalisRoomArt> pending;
    private static NovalisRoomRender render;

    private NovalisRoomDisplay() {}

    /** Queries the current visit on the client thread; READY means all local render resources exist. */
    public static Status status() {
        var client = Minecraft.getInstance();
        if (!isRoom(client.level)) {
            return Status.OUTSIDE_ROOM;
        }
        var media = RacMcClient.media();
        if (!mediaAvailable(media)) {
            return Status.WAITING_FOR_MEDIA;
        }
        return matches(client.level, media) ? status : Status.PREPARING;
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        var media = RacMcClient.media();
        if (!isRoom(client.level) || !mediaAvailable(media)) {
            retire();
            return;
        }
        if (!matches(client.level, media)) {
            retire();
            var path = media.configuredPath().orElse(null);
            if (path == null) {
                return;
            }
            visit = client.level;
            generation = media.generation();
            long requested = generation;
            status = Status.PREPARING;
            pending = LOADER.submit(() -> prepare(media, path, requested));
        }
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            return;
        }
        var client = Minecraft.getInstance();
        var media = RacMcClient.media();
        if (!matches(client.level, media)) {
            retire();
            return;
        }
        if (pending != null && pending.isDone()) {
            publish(client.level, media);
        }
        if (render != null && matches(client.level, media)) {
            try {
                render.draw(event);
            } catch (RuntimeException failure) {
                render.close();
                render = null;
                unavailable(failure);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        retire();
    }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    public static final class Reload {
        private Reload() {}

        @SubscribeEvent
        public static void register(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener((ResourceManagerReloadListener) resources -> retire());
        }
    }

    private static NovalisRoomArt prepare(Rac1MediaManager media, Path path, long requested) throws Exception {
        for (var profile : Rac1DiscCatalog.supported().profiles()) {
            // The configured path and generation are captured from the verified manager. Disc
            // identities are only match guards; an unsuccessful attempt cannot open any image.
            Rac1MediaLease lease;
            try {
                lease = media.lease(path, Rac1DiscIdentity.key(profile.revision(), profile));
            } catch (IOException mismatch) {
                continue;
            }
            try (lease) {
                if (lease.generation() != requested) {
                    throw new IOException("Novalis media generation changed.");
                }
                return NovalisRoomImporter.load(lease);
            }
        }
        throw new IOException("No supported verified Novalis room media lease.");
    }

    private static void publish(ClientLevel level, Rac1MediaManager media) {
        try {
            var art = pending.get();
            if (matches(level, media)) {
                render = new NovalisRoomRender(art);
                if (matches(level, media)) {
                    status = Status.READY;
                } else {
                    retire();
                }
            }
        } catch (CancellationException ignored) {
            retire();
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            retire();
        } catch (ExecutionException | RuntimeException failure) {
            if (matches(level, media)) {
                unavailable(failure instanceof ExecutionException ? failure.getCause() : failure);
            }
        } finally {
            pending = null;
        }
    }

    private static void unavailable(Throwable failure) {
        status = Status.UNAVAILABLE;
        // Avoid filesystem exception messages, which may contain a private media locator.
        LOGGER.warn("Novalis Gold Weapons room visuals are unavailable ({}).", failure.getClass().getSimpleName());
    }

    private static boolean isRoom(ClientLevel level) {
        return level != null && level.dimension().equals(NovalisGoldRoom.LEVEL);
    }

    private static boolean matches(ClientLevel level, Rac1MediaManager media) {
        return visit != null && visit == level && mediaAvailable(media) && generation == media.generation();
    }

    private static boolean mediaAvailable(Rac1MediaManager media) {
        return media.isReady() && !media.isChecking();
    }

    private static void retire() {
        if (pending != null) {
            pending.cancel(true);
            LOADER.purge();
            pending = null;
        }
        if (render != null) {
            render.close();
            render = null;
        }
        visit = null;
        status = Status.OUTSIDE_ROOM;
    }
}
