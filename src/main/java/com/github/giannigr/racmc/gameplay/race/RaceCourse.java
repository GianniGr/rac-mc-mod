package com.github.giannigr.racmc.gameplay.race;

import java.util.List;
import java.util.UUID;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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

    @FunctionalInterface
    interface FinishPolicy {
        /** Runs on the server thread after the race has confirmed this rider's place. */
        Payout award(ServerPlayer rider, UUID runId, int place);
    }

    record Payout(RaceView.Prize prize, int bolts) {
        static final Payout NONE = new Payout(RaceView.Prize.NONE, 0);
    }

    ResourceKey<Level> level();
    Pose entry();
    Pose start();
    List<Pose> grid();
    Pose exit();
    RaceRoute route();
    FinishPolicy finishPolicy();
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
