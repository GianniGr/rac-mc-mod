package com.github.giannigr.racmc.presentation.client.walloper;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.walloper.WalloperArt;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;

/** One local decode at a time; stale media and resource generations cannot publish. */
public final class WalloperMedia {
    private static final java.util.concurrent.Executor WORKER = Executors.newSingleThreadExecutor(job -> {
        var thread = new Thread(job, "racmc-walloper-media");
        thread.setDaemon(true);
        return thread;
    });

    private record Key(String disc, long generation, long reload) {}

    private static Key requested, loadingKey;
    private static CompletableFuture<WalloperArt.Media> loading;
    private static WalloperArt.Media current;

    private WalloperMedia() {}

    /** Client thread. Request only on item draw, shop preview, or accepted action. */
    public static WalloperArt.Media get() {
        var manager = RacMcClient.media();
        var assets = RacMcClient.assets();
        var main = assets.isReady() ? assets.content().orElse(null) : null;
        var path = manager.configuredPath();
        Key key = main != null && manager.isReady() && !manager.isChecking() && path.isPresent()
                ? new Key(main.discKey(), manager.generation(), Rac1ImportedItemDrawing.epoch()) : null;
        if (!Objects.equals(requested, key)) {
            current = null;
            requested = null;
            WalloperRendering.clearTextures();
        }
        if (loading != null && loading.isDone()) {
            try {
                var result = loading.join();
                if (loadingKey.equals(key)) current = result;
            } catch (CompletionException failure) {
                if (loadingKey.equals(key)) {
                    RacMcMod.LOGGER.warn("Original Walloper media unavailable ({})",
                            failure.getCause().getClass().getSimpleName());
                }
            }
            loading = null;
        }
        if (key != null && requested == null && loading == null) {
            requested = loadingKey = key;
            var selection = path.orElseThrow();
            loading = CompletableFuture.supplyAsync(() -> {
                try (var lease = manager.lease(selection, key.disc())) {
                    if (lease.generation() != key.generation()) throw new java.io.IOException("Stale media");
                    return WalloperArt.read(lease);
                } catch (Exception failure) {
                    throw new CompletionException(failure);
                }
            }, WORKER);
        }
        return current;
    }

    static void invalidate() {
        requested = null;
        current = null;
        WalloperRendering.clearTextures();
    }
}
