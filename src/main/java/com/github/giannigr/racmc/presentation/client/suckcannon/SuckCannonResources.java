package com.github.giannigr.racmc.presentation.client.suckcannon;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.suckcannon.SuckCannonMedia;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** One outstanding disc read, with a client-thread publication fence for selection and reload. */
final class SuckCannonResources {
    private static final Executor READER = Executors.newSingleThreadExecutor(action -> {
        var thread = new Thread(action, "racmc-suck-cannon-media");
        thread.setDaemon(true);
        return thread;
    });

    private record Key(String disc, long generation, long reload) { }

    private static Key requested;
    private static CompletableFuture<SuckCannonMedia> loading;
    private static SuckCannonMedia current;

    private SuckCannonResources() {}

    static SuckCannonMedia prepare() {
        var manager = RacMcClient.media();
        var assets = RacMcClient.assets();
        var content = assets.isReady() ? assets.content().orElse(null) : null;
        var selected = manager.configuredPath();
        Key key = manager.isReady() && !manager.isChecking() && content != null && selected.isPresent()
                ? new Key(content.discKey(), manager.generation(), Rac1ImportedItemDrawing.epoch()) : null;
        if (!Objects.equals(key, requested)) current = null;
        if (loading != null && loading.isDone()) {
            try {
                var art = loading.join();
                if (Objects.equals(key, requested)) current = art;
            } catch (CompletionException failure) {
                if (Objects.equals(key, requested)) {
                    RacMcMod.LOGGER.warn("Original Suck Cannon media unavailable ({})",
                            failure.getCause().getClass().getSimpleName());
                }
            }
            loading = null;
        }
        if (loading == null && key != null && !key.equals(requested)) {
            requested = key;
            var path = selected.orElseThrow();
            loading = CompletableFuture.supplyAsync(() -> {
                try (var lease = manager.lease(path, key.disc())) {
                    if (key.generation() != lease.generation()) throw new IOException("Stale lease");
                    lease.checkValid();
                    var art = SuckCannonMedia.load(lease, key.disc().substring(key.disc().lastIndexOf('|') + 1));
                    lease.checkValid();
                    return art;
                } catch (Exception failure) {
                    throw new CompletionException(failure);
                }
            }, READER);
        }
        return current;
    }
}
