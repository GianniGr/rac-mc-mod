package com.github.giannigr.racmc.presentation.client.ryno;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.ryno.RynoArt;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;

final class RynoMedia {
    private record Key(String disc, long generation, long reload) {}
    private static final java.util.concurrent.Executor WORKER = Executors.newSingleThreadExecutor(action -> {
        var thread = new Thread(action, "racmc-ryno-media");
        thread.setDaemon(true);
        return thread;
    });

    private static Key requested;
    private static Key reading;
    private static CompletableFuture<RynoArt.Media> pending;
    private static RynoArt.Media media;

    private RynoMedia() {}

    static RynoArt.Media get() {
        var manager = RacMcClient.media();
        var main = RacMcClient.assets().isReady() ? RacMcClient.assets().content().orElse(null) : null;
        var path = manager.configuredPath();
        Key key = main != null && manager.isReady() && !manager.isChecking() && path.isPresent()
                ? new Key(main.discKey(), manager.generation(), Rac1ImportedItemDrawing.epoch()) : null;
        if (!Objects.equals(requested, key)) {
            requested = null;
            media = null;
        }
        if (pending != null && pending.isDone()) {
            try {
                var result = pending.join();
                if (reading.equals(key)) {
                    media = result;
                    requested = reading;
                }
            } catch (CompletionException failure) {
                if (reading.equals(key)) RacMcMod.LOGGER.warn("Original R.Y.N.O. media unavailable ({})",
                        failure.getCause().getClass().getSimpleName());
            }
            pending = null;
        }
        if (key != null && requested == null && pending == null) {
            requested = reading = key;
            var selected = path.orElseThrow();
            pending = CompletableFuture.supplyAsync(() -> {
                try (var lease = manager.lease(selected, key.disc())) {
                    if (lease.generation() != key.generation()) throw new IOException("Stale R.Y.N.O. media lease");
                    return RynoArt.read(lease);
                } catch (Exception failure) {
                    throw new CompletionException(failure);
                }
            }, WORKER);
        }
        return media;
    }
}
