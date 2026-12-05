package com.github.giannigr.racmc.presentation.client.morph;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.morph.MorphORayMedia;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;

/** At most one lazy verified-disc read in flight. Obsolete media cannot publish. */
final class MorphORayResources {
    private static final java.util.concurrent.Executor WORKER = Executors.newSingleThreadExecutor(action -> {
        var thread = new Thread(action, "racmc-morph-o-ray-media");
        thread.setDaemon(true);
        return thread;
    });

    private record Key(String disc, long generation, long reload) {}

    private static Key requested;
    private static Key loadingKey;
    private static CompletableFuture<MorphORayMedia> loading;
    private static MorphORayMedia current;

    private MorphORayResources() {}

    static MorphORayMedia get(boolean needed) {
        var manager = RacMcClient.media();
        var content = RacMcClient.assets().isReady() ? RacMcClient.assets().content().orElse(null) : null;
        var path = manager.configuredPath();
        Key key = content != null && manager.isReady() && !manager.isChecking() && path.isPresent()
                ? new Key(content.discKey(), manager.generation(), Rac1ImportedItemDrawing.epoch()) : null;
        if (!Objects.equals(requested, key)) {
            current = null;
            requested = null;
        }
        if (loading != null && loading.isDone()) {
            try {
                var result = loading.join();
                if (loadingKey.equals(key) && loadingKey.equals(requested)) current = result;
            } catch (CompletionException failure) {
                if (loadingKey.equals(key)) {
                    RacMcMod.LOGGER.warn("Original Morph-o-Ray media unavailable ({})",
                            failure.getCause().getClass().getSimpleName());
                }
            }
            loading = null;
        }
        if (needed && key != null && requested == null && loading == null) {
            requested = loadingKey = key;
            var selected = path.orElseThrow();
            loading = CompletableFuture.supplyAsync(() -> {
                try (var lease = manager.lease(selected, key.disc())) {
                    if (lease.generation() != key.generation()) throw new java.io.IOException("Stale media");
                    return MorphORayMedia.read(lease);
                } catch (Exception failure) {
                    throw new CompletionException(failure);
                }
            }, WORKER);
        }
        return current;
    }
}
