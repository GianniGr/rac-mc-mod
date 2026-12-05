package com.github.giannigr.racmc.presentation.client.visibomb;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.visibomb.VisibombMedia;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;

/** At most one local media read at a time; a revoked lease cannot publish late results. */
final class VisibombResources {
    private record Key(String disc, long generation, long resources) {}

    private static final java.util.concurrent.Executor WORKER = Executors.newSingleThreadExecutor(action -> {
        var thread = new Thread(action, "racmc-visibomb-media");
        thread.setDaemon(true);
        return thread;
    });
    private static Key requested, reading;
    private static CompletableFuture<VisibombMedia> pending;
    private static VisibombMedia current;

    private VisibombResources() {}

    static VisibombMedia get() {
        var manager = RacMcClient.media();
        var assets = RacMcClient.assets();
        var cache = assets.isReady() ? assets.content().orElse(null) : null;
        var path = manager.configuredPath();
        Key key = cache != null && manager.isReady() && !manager.isChecking() && path.isPresent()
                ? new Key(cache.discKey(), manager.generation(), Rac1ImportedItemDrawing.epoch()) : null;
        if (!Objects.equals(requested, key)) {
            current = null;
            requested = null;
        }
        if (pending != null && pending.isDone()) {
            try {
                var result = pending.join();
                if (reading.equals(key)) current = result;
            } catch (CompletionException failure) {
                if (reading.equals(key)) RacMcMod.LOGGER.warn("Original Visibomb media unavailable ({})",
                        failure.getCause().getClass().getSimpleName());
            }
            pending = null;
        }
        if (key != null && requested == null && pending == null) {
            requested = reading = key;
            var selected = path.orElseThrow();
            pending = CompletableFuture.supplyAsync(() -> {
                try (var lease = manager.lease(selected, key.disc())) {
                    if (lease.generation() != key.generation()) throw new java.io.IOException("Stale Visibomb media");
                    return VisibombMedia.read(lease);
                } catch (Exception failure) {
                    throw new CompletionException(failure);
                }
            }, WORKER);
        }
        return current;
    }
}
