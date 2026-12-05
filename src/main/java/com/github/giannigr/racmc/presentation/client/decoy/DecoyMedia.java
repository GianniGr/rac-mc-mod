package com.github.giannigr.racmc.presentation.client.decoy;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.decoy.DecoyGloveArt;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;

/** One in-flight read; only the current verified disc generation can publish. */
final class DecoyMedia {
    private static final java.util.concurrent.Executor WORKER = Executors.newSingleThreadExecutor(action -> {
        var thread = new Thread(action, "racmc-decoy-media");
        thread.setDaemon(true);
        return thread;
    });

    private record Key(String disc, long generation, long epoch) {}

    private static Key requested;
    private static Key loadingKey;
    private static CompletableFuture<DecoyGloveArt.Media> loading;
    private static DecoyGloveArt.Media current;

    private DecoyMedia() {}

    static DecoyGloveArt.Media get() {
        var manager = RacMcClient.media();
        var assets = RacMcClient.assets();
        var main = assets.isReady() ? assets.content().orElse(null) : null;
        var path = manager.configuredPath();
        Key key = main != null && manager.isReady() && !manager.isChecking() && path.isPresent()
                ? new Key(main.discKey(), manager.generation(), Rac1ImportedItemDrawing.epoch()) : null;
        if (!Objects.equals(requested, key)) {
            current = null;
            requested = null;
        }
        if (loading != null && loading.isDone()) {
            try {
                var media = loading.join();
                if (loadingKey.equals(key)) current = media;
            } catch (CompletionException failure) {
                if (loadingKey.equals(key)) RacMcMod.LOGGER.warn("Original Decoy Glove media unavailable ({})",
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
                    return DecoyGloveArt.read(lease);
                } catch (Exception failure) {
                    throw new CompletionException(failure);
                }
            }, WORKER);
        }
        return current;
    }
}
