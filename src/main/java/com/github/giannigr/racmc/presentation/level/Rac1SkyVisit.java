package com.github.giannigr.racmc.presentation.level;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import org.jetbrains.annotations.Nullable;

/** The client-level identity outlives shader reloads; worker results and GPU resources do not. */
final class Rac1SkyVisit implements AutoCloseable {
    private final Object level;
    private final long generation;
    private final long seed = ThreadLocalRandom.current().nextLong();
    private long ticks;
    private long sampledCounter = 1;
    private boolean drawn;
    private boolean gpuFailed;
    private boolean closed;
    private CompletableFuture<Rac1SkyPlan> preparation = new CompletableFuture<>();
    private @Nullable Rac1SkyRender resident;

    Rac1SkyVisit(Object level, long generation) {
        this.level = level;
        this.generation = generation;
    }

    boolean matches(Object expectedLevel, long expectedGeneration) {
        return !closed && level == expectedLevel && generation == expectedGeneration;
    }

    CompletableFuture<Rac1SkyPlan> preparation() { return preparation; }

    long seed() { return seed; }

    void tick(boolean running) {
        if (running) ticks++;
    }

    long counter(float partialTick, boolean frozen) {
        long partial = frozen ? 0 : Math.clamp((long) (3 * partialTick), 0, 2);
        sampledCounter = Math.max(sampledCounter, 1 + 3 * ticks + partial);
        return sampledCounter;
    }

    boolean firstFrame() { return !drawn; }

    void drawn() { drawn = true; }

    @Nullable Rac1SkyRender resident() {
        if (resident == null && !gpuFailed && !closed) {
            var plan = preparation.getNow(null);
            if (plan != null) resident = new Rac1SkyRender(plan);
        }
        return resident;
    }

    void gpuFailed() {
        gpuFailed = true;
        releaseResident();
    }

    void reload() {
        releaseResident();
        preparation = new CompletableFuture<>();
        gpuFailed = false;
        drawn = false;
    }

    @Override public void close() {
        closed = true;
        releaseResident();
    }

    private void releaseResident() {
        try (var retired = resident) {
            resident = null;
        }
    }
}
