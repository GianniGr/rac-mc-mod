package com.github.giannigr.racmc.presentation.client.drone;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.drone.DroneArt;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;

/** At most one verified media read; a superseded generation never publishes. */
final class DroneResources {
    private static final java.util.concurrent.Executor WORKER = Executors.newSingleThreadExecutor(action -> {
        var thread = new Thread(action, "racmc-drone-media");
        thread.setDaemon(true);
        return thread;
    });

    private record Key(String disc, long generation, long reload) {}

    private static Key requested;
    private static Key loadingKey;
    private static CompletableFuture<DroneArt.Media> loading;
    private static DroneArt.Media current;

    private DroneResources() {}

    static DroneArt.Media get() {
        var manager = RacMcClient.media();
        var assets = RacMcClient.assets();
        var content = assets.isReady() ? assets.content().orElse(null) : null;
        var path = manager.configuredPath();
        Key key = content == null || !manager.isReady() || manager.isChecking() || path.isEmpty()
                ? null : new Key(content.discKey(), manager.generation(), Rac1ImportedItemDrawing.epoch());
        if (!Objects.equals(requested, key)) {
            requested = null;
            current = null;
        }
        if (loading != null && loading.isDone()) {
            try {
                var art = loading.join();
                if (loadingKey.equals(key)) current = art;
            } catch (CompletionException failure) {
                if (loadingKey.equals(key))
                    RacMcMod.LOGGER.warn("Original Drone Device media unavailable ({})",
                            failure.getCause().getClass().getSimpleName());
            }
            loading = null;
        }
        if (key != null && requested == null && loading == null) {
            requested = loadingKey = key;
            var selected = path.orElseThrow();
            loading = CompletableFuture.supplyAsync(() -> {
                try (var lease = manager.lease(selected, key.disc())) {
                    if (lease.generation() != key.generation()) throw new java.io.IOException("Stale media");
                    return DroneArt.read(lease);
                } catch (Exception failure) {
                    throw new CompletionException(failure);
                }
            }, WORKER);
        }
        return current;
    }
}
