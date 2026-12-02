package com.github.giannigr.racmc.race;

import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/** Owner-only race presentation. This record never travels from the client to the server. */
public record RaceView(ResourceLocation dimension, Phase phase, int milliseconds, int lap, int laps,
                       int place, int field, int countdown, Warning warning, List<Rival> rivals) {
    public enum Phase { CLOSED, COUNTDOWN, RACING, RECOVERING, RESULT }
    public enum Warning { NONE, MISSED_GATE, WRONG_WAY }

    public record Rival(int number, Vec3 feet, float yaw, boolean boosting) {
        public Rival {
            if (number < 0 || !RaceGate.finite(feet) || !Float.isFinite(yaw)) {
                throw new IllegalArgumentException("Invalid race presentation pose");
            }
        }
    }

    public RaceView {
        rivals = List.copyOf(rivals);
        if (milliseconds < 0 || lap < 0 || laps < lap || place < 0 || field < place
                || countdown < 0 || countdown > 3 || rivals.size() > 16) {
            throw new IllegalArgumentException("Invalid race presentation");
        }
    }

    static RaceView closed(ResourceLocation dimension) {
        return new RaceView(dimension, Phase.CLOSED, 0, 0, 0, 0, 0, 0, Warning.NONE, List.of());
    }
}
