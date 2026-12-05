package com.github.giannigr.racmc.presentation.client.swingshot;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.SwingshotMedia;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;

/** Main-thread publication; a revoked worker still occupies the single slot until it returns. */
final class SwingshotMediaSlot {
    record Key(Path path, String disc, long generation, long reload) {}

    private static final SwingshotMediaSlot CLIENT = new SwingshotMediaSlot();
    private record Job(Key key, CompletableFuture<SwingshotMedia> result) {}

    private Key requested;
    private Job pending;
    private SwingshotMedia ready;

    static Key currentKey() {
        var manager = RacMcClient.media();
        if (!manager.isReady() || manager.isChecking()) return null;
        var cache = RacMcClient.assets();
        var assets = cache.isReady() ? cache.content().orElse(null) : null;
        var path = manager.configuredPath().orElse(null);
        return assets == null || path == null ? null
                : new Key(path, assets.discKey(), manager.generation(), Rac1ImportedItemDrawing.epoch());
    }

    static SwingshotMedia get() {
        Key key = currentKey();
        var media = CLIENT.request(key, () -> begin(key));
        return Objects.equals(key, currentKey()) ? media : null;
    }

    private static CompletableFuture<SwingshotMedia> begin(Key key) {
        return CompletableFuture.supplyAsync(() -> {
            try (var lease = RacMcClient.media().lease(key.path(), key.disc())) {
                if (lease.generation() != key.generation()) throw new IOException("Stale Swingshot lease");
                return SwingshotMedia.read(lease);
            } catch (IOException failure) {
                throw new CompletionException(failure);
            }
        }, task -> {
            var worker = new Thread(task, "racmc-swingshot-media");
            worker.setDaemon(true);
            worker.start();
        });
    }

    static void publishOnTick() {
        var key = currentKey();
        CLIENT.publish(key);
        // Warm verified art ahead of a first inventory/Creative item draw.
        CLIENT.request(key, () -> begin(key));
    }

    private void select(Key key) {
        if (!Objects.equals(requested, key)) {
            requested = null;
            ready = null;
        }
    }

    SwingshotMedia request(Key key, Supplier<CompletableFuture<SwingshotMedia>> begin) {
        select(key);
        if (key != null && requested == null && pending == null) {
            requested = key;
            pending = new Job(key, begin.get());
        }
        return ready;
    }

    void publish(Key key) {
        // The hand-transform hook and baked item renderer must see the same art
        // for the whole frame even if the worker completes between their calls.
        select(key);
        if (pending != null && pending.result().isDone()) {
            Job completed = pending;
            pending = null;
            if (completed.key().equals(key)) {
                requested = key;
                try {
                    ready = completed.result().join();
                    if (!ready.unavailable().isEmpty()) {
                        RacMcMod.LOGGER.warn("Some original Swingshot media is unavailable: {}", ready.unavailable());
                    }
                } catch (CompletionException failure) {
                    RacMcMod.LOGGER.debug("Original Swingshot media generation unavailable");
                }
            }
        }
    }
}
