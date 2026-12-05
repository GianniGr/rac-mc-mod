package com.github.giannigr.racmc.presentation.client.pyrocitor;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.pyrocitor.PyrocitorMedia;
import com.github.giannigr.racmc.games.rac1.cache.Rac1CacheContent;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.client.Minecraft;

/** One outstanding import; only the current checked lease may publish local CPU assets. */
final class PyrocitorClientMedia {
    private record Request(long generation, Path path, String key) {}

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(job -> {
        Thread thread = new Thread(job, "racmc-pyrocitor-media");
        thread.setDaemon(true);
        return thread;
    });
    private static final Rac1DiscValidator CATALOG = new Rac1DiscValidator();
    private static CompletableFuture<PyrocitorMedia> pending;
    private static Request requested;
    private static PyrocitorMedia current;

    private PyrocitorClientMedia() {}

    static PyrocitorMedia current() {
        var media = RacMcClient.media();
        return requested != null && media.isReady() && !media.isChecking()
                && media.generation() == requested.generation() ? current : null;
    }

    static void update() {
        var media = RacMcClient.media();
        if (requested != null && media.generation() != requested.generation()) {
            current = null;
            requested = null;
        }
        if (!media.isReady() || media.isChecking() || pending != null || requested != null) return;
        Path path = media.configuredPath().orElse(null);
        if (path == null) return;
        String key = media.attemptResult().flatMap(result -> CATALOG.catalog().profiles().stream()
                .filter(profile -> profile.revision() == result.revision()).findFirst())
                .map(profile -> Rac1DiscIdentity.key(profile.revision(), profile))
                .orElseGet(() -> RacMcClient.assets().content().map(Rac1CacheContent::discKey).orElse(null));
        if (key == null) return;
        var request = new Request(media.generation(), path, key);
        requested = request;
        pending = CompletableFuture.supplyAsync(() -> {
            try (var lease = media.lease(request.path(), request.key())) {
                if (lease.generation() != request.generation()) return null;
                lease.checkValid();
                var art = PyrocitorMedia.load(lease, key.substring(key.lastIndexOf('|') + 1));
                lease.checkValid();
                return art;
            } catch (Exception failure) {
                if (media.generation() == request.generation()) {
                    RacMcMod.LOGGER.warn("Original Pyrocitor media unavailable ({})",
                            failure.getClass().getSimpleName());
                }
                return null;
            }
        }, WORKER);
        pending.whenComplete((art, failure) -> Minecraft.getInstance().execute(() -> {
            pending = null;
            if (requested == request && media.isReady() && !media.isChecking()
                    && media.generation() == request.generation()) current = art;
        }));
    }
}
