package com.github.giannigr.racmc.presentation.client.bigal;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.bigal.BigAlArt;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import net.minecraft.resources.ResourceLocation;

/** One lazy read in flight. CPU art and GPU textures follow verified media and resource reloads. */
final class BigAlResources {
    private static final Executor WORKER = Executors.newSingleThreadExecutor(action -> {
        var thread = new Thread(action, "racmc-big-al-media");
        thread.setDaemon(true);
        return thread;
    });
    private static final Rac1ItemTextureLease<ResourceLocation> TEXTURES = Rac1ImportedItemDrawing.textures("big_al");

    record Prepared(BigAlArt art, ResourceLocation[] textures) {}
    private record Key(Path path, String disc, long generation, long reload) {}
    private record Load(Key key, CompletableFuture<BigAlArt> result) {}

    private static Key requested;
    private static Load loading;
    private static Prepared current;
    private static boolean changingTextures;

    private BigAlResources() {}

    static void clear() {
        requested = null;
        current = null;
        // An upload callback can revoke the request. The upload owns disposal until it returns.
        if (changingTextures) return;
        changingTextures = true;
        try {
            TEXTURES.clear();
        } finally {
            changingTextures = false;
        }
    }

    static Prepared get(boolean needed) {
        // Avoid touching media at all until a Big Al has needed this feature.
        if (changingTextures || (!needed && requested == null && loading == null)) return null;
        var key = activeKey();
        if (requested != null && !requested.equals(key)) {
            clear();
            key = activeKey();
        }
        if (loading != null && loading.result().isDone()) {
            var finished = loading;
            loading = null;
            if (finished.key().equals(requested) && finished.key().equals(activeKey())) {
                key = publish(finished);
            }
        }
        if (needed && key != null && requested == null && loading == null) {
            Key selection = key;
            requested = selection;
            loading = new Load(selection, CompletableFuture.supplyAsync(() -> read(selection), WORKER));
        }
        return current;
    }

    private static Key publish(Load finished) {
        // The texture IDs are reused. Keep other publications out until this upload either
        // commits or releases its IDs, including if registration reenters the client lifecycle.
        changingTextures = true;
        try {
            Prepared prepared = null;
            try {
                var art = finished.result().join();
                var textures = TEXTURES.get(art, finished.key().reload(), art.actor().textures());
                prepared = new Prepared(art, textures.toArray(ResourceLocation[]::new));
            } catch (RuntimeException | LinkageError failure) {
                RacMcMod.LOGGER.warn("Original Big Al media unavailable", failure);
            }

            var key = activeKey();
            if (finished.key().equals(requested) && finished.key().equals(key)) {
                current = prepared;
            } else {
                requested = null;
                current = null;
            }
            if (current == null) {
                TEXTURES.clear();
                key = activeKey();
            }
            return key;
        } finally {
            changingTextures = false;
        }
    }

    private static Key activeKey() {
        var manager = RacMcClient.media();
        var assets = RacMcClient.assets();
        var content = assets.isReady() ? assets.content().orElse(null) : null;
        var path = manager.configuredPath().orElse(null);
        return manager.isReady() && !manager.isChecking() && content != null && path != null
                ? new Key(path, content.discKey(), manager.generation(), Rac1ImportedItemDrawing.epoch())
                : null;
    }

    private static BigAlArt read(Key key) {
        try (var lease = RacMcClient.media().lease(key.path(), key.disc())) {
            if (lease.generation() != key.generation()) throw new IOException("Stale Big Al media request");
            return BigAlArt.read(lease);
        } catch (Exception failure) {
            throw new CompletionException(failure);
        }
    }
}
