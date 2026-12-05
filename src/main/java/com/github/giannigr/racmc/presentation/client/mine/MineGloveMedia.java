package com.github.giannigr.racmc.presentation.client.mine;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.mine.MineGloveArt;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;

/** One local verified-media read at a time; stale generations cannot publish. */
final class MineGloveMedia {
    private record Key(String sha, long media, long reload) {}
    private record Pending(Key key, CompletableFuture<MineGloveArt.Media> result) {}
    private static final java.util.concurrent.Executor WORKER = Executors.newSingleThreadExecutor(action -> {
        var thread = new Thread(action, "racmc-mine-glove-media");
        thread.setDaemon(true);
        return thread;
    });
    private static Key requested;
    private static Pending pending;
    private static MineGloveArt.Media media;

    private MineGloveMedia() {}

    static MineGloveArt.Media get() { return get(true); }

    static MineGloveArt.Media get(boolean request) {
        var manager = RacMcClient.media();
        var config = manager.configuredPath();
        var content = RacMcClient.assets().isReady() ? RacMcClient.assets().content().orElse(null) : null;
        Key key = content == null || config.isEmpty() || !manager.isReady() || manager.isChecking() ? null
                : new Key(content.discKey(), manager.generation(), Rac1ImportedItemDrawing.epoch());
        if (!Objects.equals(requested, key)) {
            requested = null;
            media = null;
        }
        if (pending != null && pending.result().isDone()) {
            try {
                var result = pending.result().join();
                if (pending.key().equals(key)) media = result;
            } catch (CompletionException failure) {
                if (pending.key().equals(key))
                    RacMcMod.LOGGER.warn("Original Mine Glove media unavailable ({})",
                            failure.getCause().getClass().getSimpleName());
            }
            pending = null;
        }
        if (request && key != null && requested == null && pending == null) {
            requested = key;
            var path = config.orElseThrow();
            pending = new Pending(key, CompletableFuture.supplyAsync(() -> {
                try (var lease = manager.lease(path, key.sha())) {
                    if (lease.generation() != key.media()) throw new java.io.IOException("Stale Mine Glove media");
                    return MineGloveArt.read(lease);
                } catch (Exception failure) {
                    throw new CompletionException(failure);
                }
            }, WORKER));
        }
        return media;
    }
}
