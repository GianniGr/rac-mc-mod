package com.github.giannigr.racmc.levels.rac1.rilgar.floatdeck;

import java.util.Optional;

/** Class 810 phase state. No fixture clock, RNG source or level tick is selected here. */
public final class RilgarFloatClock {
    private static final float PI = (float) Math.PI;
    private static final float DEG = .017453292f;
    private static final float PITCH_RATE = 47.2f * DEG;
    private static final float ROLL_RATE = 63.7f * DEG;

    /**
     * Accepted state suitable for a later versioned save record. No revision-zero tilt:
     * state 0 stores the signed phase draws without writing pitch or roll.
     */
    public record State(long updates, float pitchPhase, float rollPhase) {
        public State {
            if (updates < 0 || !signedPhase(pitchPhase) || !signedPhase(rollPhase)) {
                throw new IllegalArgumentException("Invalid signed row-1041 phase checkpoint");
            }
        }

        double pitch() { return updates == 0 ? 0 : DEG * (float) Math.sin(pitchPhase); }
        double roll() { return updates == 0 ? 0 : 2 * DEG * (float) Math.sin(rollPhase); }
    }

    public static final class Cadence {
        private final long update;
        private final float delta;

        private Cadence(long update, float delta) {
            this.update = update;
            this.delta = delta;
        }

        boolean follows(State old) { return update - 1 == old.updates; }
    }

    private RilgarFloatClock() {}

    /**
     * The caller supplies the independently verified NTSC class-810 update delta. The pinned
     * reference uses binary32 1/60 s; another observation requires separate review, not rescaling.
     */
    public static Optional<Cadence> verifiedNtscUpdate(long update, float observedDelta) {
        return update > 0 && observedDelta == 1f / 60f
                ? Optional.of(new Cadence(update, observedDelta)) : Optional.empty();
    }

    static State next(State old, Cadence cadence) {
        if (!cadence.follows(old)) throw new IllegalArgumentException("Expected the next observed row-1041 update");
        return new State(cadence.update, wrap(old.pitchPhase + PITCH_RATE * cadence.delta),
                wrap(old.rollPhase + ROLL_RATE * cadence.delta));
    }

    private static boolean signedPhase(float phase) { return phase >= -PI && phase < PI; }

    private static float wrap(float phase) {
        if (phase >= PI) return (phase - PI) - PI;
        if (phase < -PI) return (phase + PI) + PI;
        return phase;
    }
}
