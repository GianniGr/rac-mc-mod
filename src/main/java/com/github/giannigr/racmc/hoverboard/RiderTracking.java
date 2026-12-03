package com.github.giannigr.racmc.hoverboard;

/** Chooses when the local rider can use just the normal old/current frame interpolation. */
final class RiderTracking {
    // At full boost a normal server tick covers up to .975 blocks horizontally;
    // full grounded turn is 8.5 degrees, quantized by the tracker to 360/256 degrees.
    private static final double MAX_STEP_SQUARED = 1.05 * 1.05;
    private static final float MAX_TURN = 10;

    private int arrivals;
    private boolean previousSingleSample;

    void sample() {
        if (arrivals < 2) arrivals++;
    }

    boolean advanceDirectly(boolean localReleasedRider, double distanceSquared, float turn) {
        boolean singleSample = localReleasedRider && arrivals == 1;
        boolean direct = singleSample && previousSingleSample
                && distanceSquared <= MAX_STEP_SQUARED && Math.abs(turn) <= MAX_TURN;
        previousSingleSample = singleSample;
        arrivals = 0;
        return direct;
    }

    void reset() {
        arrivals = 0;
        previousSingleSample = false;
    }
}
