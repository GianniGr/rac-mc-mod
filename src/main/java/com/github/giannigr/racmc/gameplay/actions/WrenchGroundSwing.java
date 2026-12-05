package com.github.giannigr.racmc.gameplay.actions;

/** Nominal 60 Hz gameplay landmarks, independently of any imported pose or renderer. */
public enum WrenchGroundSwing {
    A(23, 3, 0, 0, 5, 5, 7, 19, 25, 14, 35),
    B(24, 4, 1, 1, 7, 7, 9, 19, 17, 10, 39),
    C(25, 5, 2, 2, 7, 7, 27, 35, -1, 0, 45);

    public static final int UPDATES_PER_TICK = 3;
    public static final int UPDATES_PER_SECOND = 60;
    public static final int EXIT_BLEND = 6;

    public final int bodySequence, childSequence, bodyIndex, childIndex, bodyBlend, childBlend;
    private final int first, last, chainFrom, initialHistory, recoveryEnd;

    WrenchGroundSwing(int bodySequence, int childSequence, int bodyIndex, int childIndex,
            int bodyBlend, int childBlend, int first, int last, int chainFrom,
            int initialHistory, int recoveryEnd) {
        this.bodySequence = bodySequence;
        this.childSequence = childSequence;
        this.bodyIndex = bodyIndex;
        this.childIndex = childIndex;
        this.bodyBlend = bodyBlend;
        this.childBlend = childBlend;
        this.first = first;
        this.last = last;
        this.chainFrom = chainFrom;
        this.initialHistory = initialHistory;
        this.recoveryEnd = recoveryEnd;
    }

    public int recoveryEnd() { return recoveryEnd; }
    public int firstActive() { return first; }
    public int lastActive() { return last; }
    public boolean active(int age) { return age >= first && age <= last; }
    boolean canBuffer() { return chainFrom >= 0; }
    WrenchGroundSwing next() { return this == A ? B : C; }
    public WrenchGroundSwing previous() { return this == C ? B : A; }

    boolean canChain(int age, long pressAge) {
        // Nominal K advances one unit per pair of normalized updates near the handoff.
        // A 20 TPS receipt tick labels its first update (see WrenchGroundAttack).
        int history = Math.min(15, initialHistory + 2 * ((age - chainFrom) / 2));
        return canBuffer() && age >= chainFrom && age <= recoveryEnd
                && pressAge >= 0 && pressAge < history;
    }

    double contactProgress(double age) {
        return Math.clamp((age - first) / (last - first), 0, 1);
    }
}
