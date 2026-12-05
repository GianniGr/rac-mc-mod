package com.github.giannigr.racmc.presentation.client.tesla;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.tesla.TeslaClawArt;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;

/** Render and packet handling never wait for disc access. Only the current generation can publish. */
final class TeslaClawResources {
    private static final java.util.concurrent.Executor WORKER = Executors.newSingleThreadExecutor(action -> {
        var thread = new Thread(action, "racmc-tesla-media");
        thread.setDaemon(true);
        return thread;
    });

    private record Key(String disc, long generation, long reload) {}

    private static Key requested;
    private static Key loadingKey;
    private static CompletableFuture<TeslaClawArt.Media> loading;
    private static TeslaClawArt.Media current;

    private TeslaClawResources() {}

    /** Client thread. At most one read may be in flight, even when media selection changes. */
    static TeslaClawArt.Media get() {
        var manager = RacMcClient.media();
        var main = RacMcClient.assets().isReady() ? RacMcClient.assets().content().orElse(null) : null;
        var path = manager.configuredPath();
        Key key = main != null && manager.isReady() && !manager.isChecking() && path.isPresent()
                ? new Key(main.discKey(), manager.generation(), Rac1ImportedItemDrawing.epoch()) : null;
        if (!java.util.Objects.equals(requested, key)) {
            current = null;
            requested = null;
        }
        if (loading != null && loading.isDone()) {
            try {
                var result = loading.join();
                if (loadingKey.equals(key)) current = result;
            } catch (CompletionException failure) {
                if (loadingKey.equals(key)) {
                    RacMcMod.LOGGER.warn("Original Tesla Claw media unavailable ({})",
                            failure.getCause().getClass().getSimpleName());
                }
            }
            loading = null;
        }
        if (key != null && requested == null && loading == null) {
            requested = loadingKey = key;
            var selected = path.orElseThrow();
            loading = CompletableFuture.supplyAsync(() -> {
                try (var lease = manager.lease(selected, key.disc())) {
                    if (lease.generation() != key.generation()) throw new java.io.IOException("Stale media");
                    return TeslaClawArt.read(lease);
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
    }
}
