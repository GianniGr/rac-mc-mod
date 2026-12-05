package com.github.giannigr.racmc.gameplay.hoverboard;

/** Keeps a disrupted moving stream on the legacy interpolation until a confirmed stop. */
final class RiderTracking {
    // At full boost a normal server tick covers up to .975 blocks horizontally;
    // full grounded turn is 8.5 degrees, quantized by the tracker to 360/256 degrees.
    private static final double MAX_STEP_SQUARED = 1.05 * 1.05;
    private static final float MAX_TURN = 10;
    // A parked board may send a stationary sample, go quiet, and then move
    // .02125 blocks on its first drive tick. Treat this as a near-aligned start.
    private static final double NEAR_ALIGNED_START_SQUARED = .025 * .025;
    private boolean arrived;
    private boolean interrupted;
    private boolean stationary;
    private boolean previousSample;
    private boolean quietRestart;
    private boolean legacyUntilStop;

    void sample(double distanceSquared, float turn) {
        interrupted |= arrived || outsideNormalStep(distanceSquared, turn);
        stationary = distanceSquared == 0 && turn == 0;
        arrived = true;
    }

    float weight(boolean localReleasedRider, int pendingSteps, double distanceSquared, float turn) {
        float legacy = pendingSteps == 0 ? 0 : 1f / pendingSteps;
        if (!localReleasedRider || !arrived) {
            reset();
            return legacy;
        }

        // Silence also occurs during a network stall. Only a received,
        // unchanged target we already reached establishes a quiet restart.
        if (stationary && !interrupted && distanceSquared <= 1.0E-12 && turn == 0) {
            quietRestart |= legacyUntilStop;
            legacyUntilStop = false;
            arrived = false;
            previousSample = !quietRestart;
            return legacy;
        }

        boolean nearAligned = distanceSquared <= NEAR_ALIGNED_START_SQUARED && turn == 0;
        legacyUntilStop |= interrupted || (quietRestart && !nearAligned) || outsideNormalStep(distanceSquared, turn);
        float weight = previousSample && !legacyUntilStop ? 1 : legacy;
        arrived = interrupted = quietRestart = false;
        previousSample = true;
        return weight;
    }

    void reset() {
        if (previousSample) {
            // After a quiet sample, a small launch can start a fresh stream.
            // Silence after moving, on the other hand, cannot prove a stop.
            if (stationary && !arrived) quietRestart = true;
            else legacyUntilStop = true;
        }
        arrived = interrupted = previousSample = false;
    }

    void rebase() {
        reset();
        legacyUntilStop = true;
    }

    void startSeat() {
        reset();
        quietRestart = legacyUntilStop = false;
    }

    private static boolean outsideNormalStep(double distanceSquared, float turn) {
        return distanceSquared > MAX_STEP_SQUARED || Math.abs(turn) > MAX_TURN;
    }
}
