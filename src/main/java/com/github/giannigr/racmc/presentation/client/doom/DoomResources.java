package com.github.giannigr.racmc.presentation.client.doom;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.doom.DoomMedia;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;

/** Only one asynchronous read can be in flight; an old media or reload generation cannot publish. */
final class DoomResources {
    private static final java.util.concurrent.Executor WORKER = Executors.newSingleThreadExecutor(action -> {
        var thread = new Thread(action, "racmc-glove-of-doom-media");
        thread.setDaemon(true);
        return thread;
    });

    private record Key(String disc, long generation, long reload) {}

    private static Key requested;
    private static Key reading;
    private static CompletableFuture<DoomMedia> pending;
    private static DoomMedia current;

    private DoomResources() {}

    static DoomMedia get() {
        var manager = RacMcClient.media();
        var main = RacMcClient.assets().isReady() ? RacMcClient.assets().content().orElse(null) : null;
        var path = manager.configuredPath();
        Key key = main != null && manager.isReady() && !manager.isChecking() && path.isPresent()
                ? new Key(main.discKey(), manager.generation(), Rac1ImportedItemDrawing.epoch()) : null;
        if (!Objects.equals(requested, key)) {
            requested = null;
            current = null;
        }
        if (pending != null && pending.isDone()) {
            try {
                var media = pending.join();
                if (reading.equals(key)) current = media;
            } catch (CompletionException failure) {
                if (reading.equals(key)) RacMcMod.LOGGER.warn("Original Glove of Doom media unavailable ({})",
                        failure.getCause().getClass().getSimpleName());
            }
            pending = null;
        }
        if (key != null && requested == null && pending == null) {
            requested = reading = key;
            var selected = path.orElseThrow();
            pending = CompletableFuture.supplyAsync(() -> {
                try (var lease = manager.lease(selected, key.disc())) {
                    if (lease.generation() != key.generation()) throw new java.io.IOException("Stale selected media");
                    return DoomMedia.read(lease);
                } catch (Exception failure) {
                    throw new CompletionException(failure);
                }
            }, WORKER);
        }
        return current;
    }
}
