package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.presentation.level.NovalisLevelDisplay.Status;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Client-thread request ownership; the worker creates CPU data only. */
final class NovalisLevelLoad<T> implements AutoCloseable {
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 15, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), runnable -> {
                var thread = new Thread(runnable, "racmc-original-level");
                thread.setDaemon(true);
                return thread;
            });
    private Object level;
    private long generation;
    private Future<T> pending;
    private Status status = Status.PREPARING;
    private boolean waitingForProgram;
    private boolean closed;

    NovalisLevelLoad() {
        worker.allowCoreThreadTimeOut(true);
    }

    boolean matches(Object expectedLevel, long expectedGeneration) {
        return !closed && level != null && level == expectedLevel && generation == expectedGeneration;
    }

    boolean isClosed() {
        return closed;
    }

    Status status(Object expectedLevel, long expectedGeneration) {
        if (!matches(expectedLevel, expectedGeneration)) {
            return Status.PREPARING;
        }
        return waitingForProgram ? Status.UNAVAILABLE : status;
    }

    void opaqueDrawn(Object expectedLevel, long expectedGeneration) {
        if (matches(expectedLevel, expectedGeneration) && !waitingForProgram
                && pending == null && status == Status.PREPARING) {
            status = Status.READY;
        }
    }

    boolean failed(Object expectedLevel, long expectedGeneration) {
        return matches(expectedLevel, expectedGeneration) && status == Status.UNAVAILABLE;
    }

    /** Keeps tick-side deduplication in place for this identity while the shader is absent. */
    boolean programMissing(Object expectedLevel, long expectedGeneration) {
        if (!matches(expectedLevel, expectedGeneration) || waitingForProgram || status == Status.UNAVAILABLE) {
            return false;
        }
        waitingForProgram = true;
        cancelPending();
        return true;
    }

    /** Reopens just the waiting request, once a render callback actually sees the program again. */
    boolean programRestored(Object expectedLevel, long expectedGeneration) {
        if (!matches(expectedLevel, expectedGeneration) || !waitingForProgram) {
            return false;
        }
        invalidate();
        return true;
    }

    void unavailable(Object expectedLevel, long expectedGeneration) {
        if (matches(expectedLevel, expectedGeneration)) {
            cancelPending();
            waitingForProgram = false;
            status = Status.UNAVAILABLE;
        }
    }

    void start(Object newLevel, long newGeneration, Callable<T> prepare) {
        if (closed || matches(newLevel, newGeneration)) {
            return;
        }
        invalidate();
        pending = worker.submit(prepare);
        level = newLevel;
        generation = newGeneration;
    }

    /** A completed request is consumed once, including failures. Never waits for a running read. */
    T poll(Object expectedLevel, long expectedGeneration) throws ExecutionException, InterruptedException {
        if (!matches(expectedLevel, expectedGeneration) || pending == null || !pending.isDone()) {
            return null;
        }
        Future<T> completed = pending;
        pending = null;
        return completed.get();
    }

    void invalidate() {
        level = null;
        status = Status.PREPARING;
        waitingForProgram = false;
        cancelPending();
    }

    private void cancelPending() {
        if (pending != null) {
            pending.cancel(true);
            worker.purge();
            pending = null;
        }
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        invalidate();
        worker.shutdownNow();
    }
}
