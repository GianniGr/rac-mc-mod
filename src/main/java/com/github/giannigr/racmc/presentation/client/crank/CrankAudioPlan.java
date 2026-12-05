package com.github.giannigr.racmc.presentation.client.crank;

/** Audio edges derived from a continuous observation of accepted progress for one installation. */
final class CrankAudioPlan {
    private long newest = Long.MIN_VALUE;
    private double progress;
    private boolean complete;
    private boolean moving;
    private boolean loop;

    record Cues(boolean startTravel, boolean stopTravel, boolean arrive, boolean complete) {}

    static final Cues QUIET = new Cues(false, false, false, false);

    Cues accept(long sequence, double accepted, boolean advancing, boolean completed) {
        if (sequence <= newest || !(accepted >= 0 && accepted <= 1)) return QUIET;
        if (newest == Long.MIN_VALUE) {
            remember(sequence, accepted, advancing, completed);
            return QUIET;
        }
        boolean arrived = accepted != progress && (accepted == 0 || accepted == 1);
        boolean start = advancing && !moving && !arrived;
        boolean stop = loop && (!advancing || arrived);
        loop = start || loop && !stop;
        var cues = new Cues(start, stop, arrived, !complete && completed && accepted == 1);
        remember(sequence, accepted, advancing, completed);
        return cues;
    }

    /** Tracking loss stops the actual travel voice. The next snapshot establishes a quiet baseline. */
    Cues forget() {
        var cues = loop ? new Cues(false, true, false, false) : QUIET;
        newest = Long.MIN_VALUE;
        loop = false;
        return cues;
    }

    private void remember(long sequence, double accepted, boolean advancing, boolean completed) {
        newest = sequence;
        progress = accepted;
        complete = completed;
        moving = advancing;
    }
}
