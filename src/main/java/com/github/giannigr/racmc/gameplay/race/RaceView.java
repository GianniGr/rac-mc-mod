package com.github.giannigr.racmc.gameplay.race;

import java.util.UUID;
import net.minecraft.resources.ResourceLocation;

/** Private HUD state. The public pose stream has no warning or prize fields. */
public record RaceView(ResourceLocation dimension, UUID raceId, Phase phase, int milliseconds, int lap, int laps,
                       int place, int field, int countdown, Warning warning, Prize prize, int bolts, boolean hostOrigin) {
    public enum Phase { CLOSED, COUNTDOWN, RACING, RECOVERING, RESULT }
    public enum Warning { NONE, MISSED_GATE, WRONG_WAY }
    public enum Prize { NONE, PAID, PENDING }

    public RaceView {
        if (milliseconds < 0 || lap < 0 || laps < lap || place < 0 || field < place
                || countdown < 0 || countdown > 3 || (prize == Prize.NONE ? bolts != 0
                : phase != Phase.RESULT || (bolts != 500 && bolts != 1000 && bolts != 2000))) {
            throw new IllegalArgumentException("Invalid race presentation");
        }
    }

    static RaceView closed(ResourceLocation dimension, UUID raceId) {
        return new RaceView(dimension, raceId, Phase.CLOSED, 0, 0, 0, 0, 0, 0, Warning.NONE, Prize.NONE, 0, false);
    }
}
