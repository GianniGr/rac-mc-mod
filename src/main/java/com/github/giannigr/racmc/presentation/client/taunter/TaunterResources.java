package com.github.giannigr.racmc.presentation.client.taunter;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.taunter.TaunterMedia;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;

/** Demand-load one verified media generation at a time off the render and audio threads. */
final class TaunterResources {
    private static final java.util.concurrent.Executor WORKER = Executors.newSingleThreadExecutor(action -> {
        var thread = new Thread(action, "racmc-taunter-media");
        thread.setDaemon(true);
        return thread;
    });

    private record Key(String disc, long generation, long reload) {}
    private static Key requested;
    private static Key loadingKey;
    private static CompletableFuture<TaunterMedia> loading;
    private static TaunterMedia current;

    private TaunterResources() {}

    static TaunterMedia get(boolean demand) {
        var manager = RacMcClient.media();
        var main = RacMcClient.assets().isReady() ? RacMcClient.assets().content().orElse(null) : null;
        var path = manager.configuredPath();
        Key key = main != null && manager.isReady() && !manager.isChecking() && path.isPresent()
                ? new Key(main.discKey(), manager.generation(), Rac1ImportedItemDrawing.epoch()) : null;
        if (!Objects.equals(requested, key)) {
            requested = null;
            current = null;
        }
        if (loading != null && loading.isDone()) {
            try {
                var result = loading.join();
                if (loadingKey.equals(key)) {
                    current = result;
                    requested = key;
                }
            } catch (CompletionException failure) {
                if (loadingKey.equals(key)) {
                    requested = key;
                    RacMcMod.LOGGER.warn("Original Taunter media unavailable ({})",
                            failure.getCause().getClass().getSimpleName());
                }
            }
            loading = null;
        }
        if (demand && key != null && requested == null && loading == null) {
            requested = loadingKey = key;
            var selected = path.orElseThrow();
            loading = CompletableFuture.supplyAsync(() -> {
                try (var lease = manager.lease(selected, key.disc())) {
                    if (lease.generation() != key.generation()) throw new java.io.IOException("Stale media");
                    return TaunterMedia.read(lease);
                } catch (Exception failure) {
                    throw new CompletionException(failure);
                }
            }, WORKER);
        }
        return current;
    }
}
