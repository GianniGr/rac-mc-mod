package com.github.giannigr.racmc.gameplay.race;

import com.github.giannigr.racmc.gameplay.hoverboard.Rac1Hoverboard;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionWorld;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Binds the Rilgar terrain and hoverboard seam to the course-neutral race. */
final class RilgarRaceInstallation implements RaceCourse {
    private final RaceRoute route;
    private final List<Pose> grid;
    private final List<Pose> recoveries;
    private final List<RaceRival.Lane> rivals;
    private final Pose entry;
    private final Pose exit;

    RilgarRaceInstallation() {
        var gates = new ArrayList<RaceGate>();
        for (var gate : RilgarRaceCourse.gates()) {
            var alternate = gate.alternate();
            gates.add(new RaceGate(gate.center(), gate.forward(), opening(gate.road()),
                    alternate == null ? null : opening(alternate)));
        }
        var legs = RilgarRaceCourse.rankLegs();
        route = new RaceRoute(gates, legs.stream().map(RaceRoute.Leg::along).toList(), 3, true);
        grid = RilgarRaceCourse.startGrid().stream().map(RilgarRaceInstallation::pose).toList();
        recoveries = RilgarRaceCourse.recoverySpots().stream().map(RilgarRaceInstallation::pose).toList();
        rivals = RilgarRacers.fit(grid, legs, gates.getLast());
        entry = pose(RilgarRaceCourse.entry());
        exit = pose(RilgarRaceCourse.exit());
    }

    private static RaceGate.Opening opening(RilgarRaceCourse.Gate.Opening bounds) {
        return new RaceGate.Opening(bounds.minLateral(), bounds.maxLateral(), bounds.minY(), bounds.maxY());
    }

    private static Pose pose(RilgarRaceCourse.Pose pose) {
        return new Pose(pose.position(), pose.yaw());
    }

    @Override public ResourceKey<Level> level() { return RilgarRaceCourse.LEVEL; }
    @Override public Pose entry() { return entry; }
    @Override public Pose start() { return grid.getFirst(); }
    @Override public List<Pose> grid() { return grid; }
    @Override public Pose exit() { return exit; }
    @Override public RaceRoute route() { return route; }
    @Override public FinishPolicy finishPolicy() { return RilgarRaceInstallation::awardPodium; }
    @Override public List<RaceRival.Lane> rivals() { return rivals; }
    @Override public List<RacePickup> pickups() { return RilgarBoosts.PICKUPS; }

    static Payout awardPodium(ServerPlayer rider, UUID runId, int place) {
        int bolts = Rac1BoltLedger.racePrize(place);
        return switch (Rac1BoltLedger.confirmRaceFinish(rider, runId, place)) {
            case PAID, ALREADY_PAID -> new Payout(RaceView.Prize.PAID, bolts);
            case PENDING -> new Payout(RaceView.Prize.PENDING, bolts);
            case NONE -> Payout.NONE;
        };
    }

    @Override public @Nullable List<RaceRival> rivalField(ServerLevel level) {
        if (usesOriginalGeometry(level)) {
            var prepared = NovalisCollisionWorld.originalRaceMedia(level);
            return prepared == null ? null : RilgarRacers.original(prepared.rilgarRacers(), prepared.mesh(), route, level);
        }
        return NovalisCollisionWorld.matchesActiveGeometry(level) ? RaceCourse.super.rivalField(level) : null;
    }

    @Override public boolean raceGeometryReady(ServerLevel level) {
        if (usesOriginalGeometry(level)) {
            return NovalisCollisionWorld.originalRaceMedia(level) != null;
        }
        return NovalisCollisionWorld.matchesActiveGeometry(level);
    }

    private static boolean usesOriginalGeometry(ServerLevel level) {
        return NovalisCollisionWorld.identity(level.getServer(), level.dimension()).original();
    }

    @Override
    public List<Pose> recovery(int nextGate, Vec3 rider) {
        var leg = route.legs().get(nextGate);
        var gate = route.gates().get(nextGate);
        var priorLeg = route.legs().get(Math.floorMod(nextGate - 1, route.legs().size()));
        double station = leg.progress(rider);
        var candidates = new ArrayList<>(recoveries);
        candidates.removeIf(pose -> gate.signedDistance(pose.feet()) > 0.02
                || (leg.distanceToSqr(pose.feet()) <= priorLeg.distanceToSqr(pose.feet())
                    && leg.progress(pose.feet()) > station));
        candidates.sort(Comparator.comparingDouble(pose -> pose.feet().subtract(rider).horizontalDistanceSqr()));
        return candidates;
    }

    @Override public boolean ready(ServerLevel level, Pose pose) {
        return RilgarRaceCourse.isReady(level, new RilgarRaceCourse.Pose(pose.feet(), pose.yaw()));
    }

    @Override public @Nullable Pose fitRecoveryPose(ServerLevel level, Pose candidate) {
        var feet = RilgarRaceCourse.fitRecoveryFeet(level, candidate.feet());
        return feet == null ? null : new Pose(feet, candidate.yaw());
    }

    @Override public boolean outOfBounds(Vec3 feet) { return RilgarRaceCourse.isOutOfBounds(feet); }

    static @Nullable RaceBoard spawn(ServerPlayer rider, Pose start, RaceBoard.Listener listener) {
        var adapter = new NativeBoard();
        adapter.board = Rac1Hoverboard.spawnForEvent(rider, start.feet(), start.yaw(), (board, player, sample) -> {
            if (adapter.board != board) return;
            List<RaceMotion> pieces = sample.pieces().stream().map(piece -> new RaceMotion(
                    piece.from(), piece.to(), piece.startFraction(), piece.endFraction())).toList();
            listener.moved(adapter, player, new RaceBoard.Sample(sample.gameTick(), sample.mountSession(),
                    sample.heading(), board.position(), pieces, board.isBoardGrounded(), board.isInWater() || board.isInLava()));
        });
        return adapter.board == null ? null : adapter;
    }

    private static final class NativeBoard implements RaceBoard {
        Rac1Hoverboard board;

        @Override public Vec3 feet() { return board.position(); }
        @Override public int entityId() { return board.getId(); }
        @Override public float yaw() { return board.getYRot(); }
        @Override public int mountSession() { return board.mountSession(); }
        @Override public boolean mountedBy(ServerPlayer rider) { return board.isMountedBy(rider); }
        @Override public boolean release(ServerPlayer rider, boolean released) {
            return board.setReleased(rider, released);
        }
        @Override public boolean recover(ServerPlayer rider, Pose pose) {
            return board.recover(rider, pose.feet(), pose.yaw());
        }
        @Override public boolean boost(ServerPlayer rider, int ticks) { return board.grantPickupBoost(rider, ticks); }
        @Override public void scrub(ServerPlayer rider, double retainedSpeed) { board.scrubSpeed(rider, retainedSpeed); }
        @Override public void retire() { board.discard(); }
    }
}
