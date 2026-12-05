package com.github.giannigr.racmc.presentation.client.shiptravel;

import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Single bounded worker. A discarded screen cannot receive or retain a prepared package. */
final class ShipTravelLoad<T> implements AutoCloseable {
    private static final ThreadPoolExecutor EXECUTOR = new ThreadPoolExecutor(0, 1, 20, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), task -> {
                Thread thread = new Thread(task, "racmc-ship-travel-media");
                thread.setDaemon(true);
                return thread;
            });

    @FunctionalInterface
    interface Reader<T> {
        T read(Rac1MediaLease lease) throws IOException;
    }

    record Selection(Path path, String discKey, long generation) {
        boolean current(Rac1MediaManager media) {
            return media.isReady() && !media.isChecking() && media.generation() == generation;
        }
    }

    private FutureTask<T> pending;

    ShipTravelLoad(Rac1MediaManager media, Selection selection, Reader<T> reader) {
        pending = new FutureTask<>(() -> {
            try (Rac1MediaLease lease = media.lease(selection.path(), selection.discKey())) {
                if (lease.generation() != selection.generation()) {
                    throw new IOException("Ship travel media selection changed before loading");
                }
                lease.checkValid();
                T result = reader.read(lease);
                lease.checkValid();
                return result;
            }
        });
        EXECUTOR.execute(pending);
    }

    /** Client-thread transfer; the screen must first check its owner and selection. */
    T takeReady() throws ExecutionException, InterruptedException {
        if (pending == null || !pending.isDone()) return null;
        FutureTask<T> ready = pending;
        pending = null;
        return ready.get();
    }

    @Override public void close() {
        if (pending != null) {
            pending.cancel(true);
            EXECUTOR.remove(pending);
            pending = null;
        }
    }
}
