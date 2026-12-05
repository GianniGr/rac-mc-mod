package com.github.giannigr.racmc.levels.rac1.rilgar.lift;

import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Scope;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformMovement;

/** Recovery state belongs to one admitted watcher and that recipient's movement queue. */
final class RilgarLiftWatch {
    private record Correction(long rejected, long retiredThrough, int teleportId) {}

    final Scope scope;
    long lastSubscribe;
    private Correction correction;

    RilgarLiftWatch(Scope scope, long time) {
        this.scope = scope;
        lastSubscribe = time;
    }

    boolean canCarry(PlatformMovement movement) {
        return correction == null && movement.canCarryOnPlatform(scope);
    }

    void acknowledge(long sequence, PlatformMovement movement) {
        if (correction == null) movement.acknowledgePlatformStep(scope, sequence);
    }

    void rebasing(long sequence, long retiredThrough, int teleportId) {
        correction = new Correction(sequence, retiredThrough, teleportId);
    }

    RilgarLiftNetwork.Baseline baseline(PlatformMovement movement, Runnable rebase,
                                        RilgarLiftNetwork.Snapshot snapshot) {
        if (correction == null || !movement.canCarryOnPlatform()) return null;
        if (correction.teleportId != movement.platformTeleportId()) {
            // A vanilla retry or an unrelated teleport superseded the old id. Wait
            // for that acknowledgement, then take a fresh authoritative baseline.
            rebase.run();
            correction = new Correction(correction.rejected, correction.retiredThrough, movement.platformTeleportId());
            return null;
        }
        var result = new RilgarLiftNetwork.Baseline(snapshot, correction.rejected, correction.retiredThrough);
        correction = null;
        return result;
    }

    boolean correcting() {
        return correction != null;
    }
}
