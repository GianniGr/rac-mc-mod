package com.github.giannigr.racmc.gameplay.race;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/** Public, complete snapshot of the racer poses tracked by this recipient. */
public record RaceScene(ResourceLocation dimension, UUID raceId, long sequence, long gameTick,
                        int elapsedTicks, List<Racer> racers) {
    public static final int GRID_SIZE = 5;

    /** A zero board ID is an AI pose; human boards and riders use normal entity rendering. */
    public record Racer(int slot, int boardId, Vec3 feet, float yaw) {
        public Racer {
            if (slot < 0 || slot >= GRID_SIZE || boardId < 0 || !RaceGate.finite(feet) || !Float.isFinite(yaw)) {
                throw new IllegalArgumentException("Invalid race pose");
            }
        }

        public boolean rival() { return boardId == 0; }
    }

    public RaceScene {
        racers = List.copyOf(racers);
        var slots = new HashSet<Integer>();
        if (sequence <= 0 || gameTick < 0 || elapsedTicks < 0 || racers.size() > GRID_SIZE
                || racers.stream().anyMatch(racer -> !slots.add(racer.slot()))) {
            throw new IllegalArgumentException("Invalid race snapshot");
        }
    }
}
