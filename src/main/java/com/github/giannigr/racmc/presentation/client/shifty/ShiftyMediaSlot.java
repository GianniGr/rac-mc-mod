package com.github.giannigr.racmc.presentation.client.shifty;

import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Function;

/** One actor package and one in-flight read for the whole client. Only the client publishes it. */
public final class ShiftyMediaSlot<Decoded, Ready> {
    public record Selection(Path path, String discKey, long mediaGeneration, long resourceGeneration) {}

    private final Executor worker;
    private final Function<Selection, Decoded> read;
    private final Function<Decoded, Ready> publish;
    private final Consumer<Ready> release;
    private final Consumer<Throwable> report;
    private Selection selection;
    private Selection reading;
    private CompletableFuture<Decoded> pending;
    private Ready ready;
    private boolean attempted;

    public ShiftyMediaSlot(Executor worker, Function<Selection, Decoded> read, Function<Decoded, Ready> publish,
                           Consumer<Ready> release, Consumer<Throwable> report) {
        this.worker = worker;
        this.read = read;
        this.publish = publish;
        this.release = release;
        this.report = report;
    }

    public Ready update(Selection current, boolean needed) {
        if (!Objects.equals(selection, current)) {
            selection = current;
            attempted = false;
            if (ready != null) {
                release.accept(ready);
                ready = null;
            }
        }

        if (pending != null && pending.isDone() && (needed || reading != selection)) {
            var finished = pending;
            pending = null;
            // Identity is intentional: even A -> revoked -> A must reject the first A's result.
            if (reading == selection) {
                try {
                    ready = publish.apply(finished.join());
                } catch (CompletionException failure) {
                    report.accept(failure.getCause());
                } catch (RuntimeException failure) {
                    report.accept(failure);
                }
            }
            reading = null;
        }

        // Let the obsolete job drain before enqueuing any replacement. Media lease reads check
        // generation on the worker; no thread or queue is created per entity or selection change.
        if (needed && selection != null && !attempted && pending == null) {
            attempted = true;
            Selection request = reading = selection;
            pending = CompletableFuture.supplyAsync(() -> read.apply(request), worker);
        }
        return ready;
    }
}
