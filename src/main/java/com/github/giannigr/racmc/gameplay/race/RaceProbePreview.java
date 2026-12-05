package com.github.giannigr.racmc.gameplay.race;

/** Opt-in comparison of a higher lateral probe against the same Original race terrain. */
public final class RaceProbePreview {
    public static final double RISE = Boolean.getBoolean("racmc.raceRaisedProbePreview") ? .25 : 0;

    private RaceProbePreview() {}
}
