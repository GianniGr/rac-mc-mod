package com.github.giannigr.racmc.gameplay.race;

import java.util.List;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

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
    /** A fresh field for admission; null means the course's required inputs are unavailable. */
    default @Nullable List<RaceRival> rivalField(ServerLevel level) {
        return rivals().stream().map(lane -> new RaceRival(lane, route())).toList();
    }
    default boolean raceGeometryReady(ServerLevel level) { return true; }
    List<RacePickup> pickups();
    List<Pose> recovery(int nextGate, Vec3 rider);
    /** Fits a selected recovery candidate to its surface, or rejects that candidate. */
    default @Nullable Pose fitRecoveryPose(ServerLevel level, Pose candidate) { return candidate; }
    boolean ready(ServerLevel level, Pose pose);
    boolean outOfBounds(Vec3 feet);
}
