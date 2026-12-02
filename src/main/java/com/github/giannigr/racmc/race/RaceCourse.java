package com.github.giannigr.racmc.race;

import java.util.List;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Boundary between the standalone event rules and one native track fit. */
interface RaceCourse {
    record Pose(Vec3 feet, float yaw) {
        public Pose {
            if (!RaceGate.finite(feet) || !Float.isFinite(yaw)) throw new IllegalArgumentException("Invalid race pose");
        }
    }

    ResourceKey<Level> level();
    Pose entry();
    Pose start();
    List<Pose> grid();
    Pose exit();
    RaceRoute route();
    List<RaceRival.Lane> rivals();
    List<RacePickup> pickups();
    List<Pose> recovery(int nextGate, Vec3 rider);
    boolean ready(ServerLevel level, Pose pose);
    boolean outOfBounds(Vec3 feet);
}
