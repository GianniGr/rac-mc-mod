package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager.LeaseEpoch;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import org.jetbrains.annotations.Nullable;

/** The client-level identity outlives shader reloads; worker results and GPU resources do not. */
final class Rac1SkyVisit implements AutoCloseable {
    private final Object level;
    private final long visitGeneration;
    private long generation;
    private final long seed = ThreadLocalRandom.current().nextLong();
    private long ticks;
    private long sampledCounter = 1;
    private boolean drawn;
    private boolean gpuFailed;
    private boolean closed;
    private CompletableFuture<Rac1SkyPlan> preparation = new CompletableFuture<>();
    private @Nullable Rac1SkyRender resident;

    Rac1SkyVisit(Object level, LeaseEpoch epoch) {
        this.level = level;
        this.visitGeneration = epoch.visitGeneration();
        this.generation = epoch.generation();
    }

    boolean matches(Object expectedLevel, long expectedGeneration) {
        return !closed && level == expectedLevel && generation == expectedGeneration;
    }

    boolean sameVisit(Object expectedLevel, LeaseEpoch epoch) {
        return !closed && level == expectedLevel && visitGeneration == epoch.visitGeneration();
    }

    boolean renew(Object expectedLevel, LeaseEpoch epoch) {
        if (!sameVisit(expectedLevel, epoch)) return false;
        if (generation != epoch.generation()) {
            reload();
            generation = epoch.generation();
        }
        return true;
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
