package com.github.giannigr.racmc.rilgar.lift;

import com.github.giannigr.racmc.novalis.platform.PlatformMovement;

/** Recovery state belongs to one admitted watcher and that recipient's movement queue. */
final class RilgarLiftWatch {
    private record Correction(long rejected, long retiredThrough, int teleportId) {}

    final long token;
    long lastSubscribe;
    private long firstCarry, lastCarry, acknowledged;
    private Correction correction;

    RilgarLiftWatch(long token, long time) {
        this.token = token;
        lastSubscribe = time;
    }

    void recorded(long sequence) {
        if (firstCarry == 0) firstCarry = sequence;
        lastCarry = sequence;
    }

    boolean canCarry(PlatformMovement movement) {
        return correction == null && movement.canCarryOnPlatform();
    }

    void acknowledge(long sequence, PlatformMovement movement) {
        if (correction == null && wasSent(sequence) && movement.hasPlatformStep(sequence)) {
            movement.acknowledgePlatformStep(sequence);
            if (!movement.hasPlatformStep(sequence)) acknowledged = sequence;
        }
    }

    void reject(long sequence, PlatformMovement movement, Runnable rebase) {
        if (correction == null && wasSent(sequence)) {
            rebase.run(); // Vanilla position rebase already clears this connection's carry queue.
            correction = new Correction(sequence, lastCarry, movement.platformTeleportId());
        }
    }

    private boolean wasSent(long sequence) {
        return firstCarry > 0 && sequence >= firstCarry && sequence <= lastCarry && sequence > acknowledged;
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
        acknowledged = result.retiredThrough();
        firstCarry = 0;
        lastCarry = 0;
        return result;
    }

    boolean correcting() {
        return correction != null;
    }
}
