package com.github.giannigr.racmc.gameplay.race;

import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import com.github.giannigr.racmc.gameplay.travel.ArrivalOccupancy;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarTerrain;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** One server-thread reservation and running session per physical course. */
final class RaceServer {
    enum Start { STARTED, WRONG_COURSE, BUSY, NOT_AT_START, UNSAFE, MOUNT_DENIED, ORIGINAL_UNAVAILABLE }

    private static final int TIME_LIMIT = 20 * 60 * 15;
    private static final double ENTRY_REACH_SQR = 3 * 3;
    private static final double PLACEMENT_EPSILON_SQR = 1e-8;

    private final Map<ResourceKey<Level>, RaceCourse> courses = new HashMap<>();
    private final Map<ResourceKey<Level>, Run> running = new HashMap<>();
    private final RaceBoard.Factory boards;
    private final BiConsumer<ServerPlayer, RaceView> feedback;
    private final RaceAudience audience;
    final RaceLobbies lobbies = new RaceLobbies(this);

    RaceServer(List<RaceCourse> courses, RaceBoard.Factory boards, BiConsumer<ServerPlayer, RaceView> feedback,
               RaceAudience audience) {
        for (RaceCourse course : courses) {
            if (this.courses.put(course.level(), course) != null) {
                throw new IllegalArgumentException("More than one race for a physical course");
            }
        }
        this.boards = boards;
        this.feedback = feedback;
        this.audience = audience;
    }

    RaceCourse course(ServerPlayer player) {
        return courses.get(player.serverLevel().dimension());
    }

    boolean occupied(RaceCourse course) {
        return running.containsKey(course.level());
    }

    Start start(ServerPlayer player) {
        var course = course(player);
        if (course == null) return Start.WRONG_COURSE;
        if (occupied(course) || lobbies.forming(course)) return Start.BUSY;
        if (!canStage(player) || (player.distanceToSqr(course.entry().feet()) > ENTRY_REACH_SQR
                && player.distanceToSqr(course.exit().feet()) > ENTRY_REACH_SQR)
                || player.distanceToSqr(course.start().feet()) > ENTRY_REACH_SQR) return Start.NOT_AT_START;
        return admit(course, UUID.randomUUID(), List.of(player), null);
    }

    Start admit(RaceCourse course, UUID id, List<ServerPlayer> players, @Nullable RilgarRaceLobby.Host host) {
        if (occupied(course)) return Start.BUSY;
        var level = players.getFirst().serverLevel();
        var field = course.rivalField(level);
        if (field == null) return Start.ORIGINAL_UNAVAILABLE;
        var entrants = new ArrayList<Entrant>();
        var assigned = new ArrayList<AABB>();
        var rivals = new ArrayList<RaceRival>();
        boolean solo = players.size() == 1;
        var grid = course.grid();
        if (players.size() > grid.size()) return Start.UNSAFE;

        for (int slot = 0; slot < grid.size(); slot++) {
            var pose = grid.get(slot);
            if (entrants.size() < players.size()) {
                var rider = players.get(entrants.size());
                if (rider.serverLevel() != level || !canStage(rider)
                        || !safeStanding(level, rider, rider.position())
                        || (host != null && !host.canInteract(rider))) return Start.UNSAFE;
                var envelope = gridEnvelope(rider, pose.feet());
                if (ready(course, rider, pose) && assigned.stream().noneMatch(envelope::intersects)) {
                    entrants.add(new Entrant(rider, slot, pose, course.route()));
                    assigned.add(envelope);
                    continue;
                }
                if (slot == 0) return Start.UNSAFE;
            }
            if (slot == 0) continue;
            var rival = field.get(slot - 1);
            if (course.ready(level, rival.stagingPose(pose))) {
                rivals.add(rival);
            } else if (solo) {
                return Start.UNSAFE;
            }
        }
        if (entrants.size() != players.size()) return Start.UNSAFE;

        var run = new Run(course, level, id, entrants, rivals, host);
        // Spawn, teleport and mount callbacks may dispatch other mod listeners inline.
        running.put(course.level(), run);
        try {
            for (var entrant : run.entrants) {
                var player = entrant.player;
                if (run.aborted || player.serverLevel() != level || !canStage(player)
                        || player.position().distanceToSqr(entrant.origin.feet()) > PLACEMENT_EPSILON_SQR
                        || !ready(course, player, entrant.grid) || (host != null && !host.canInteract(player))) {
                    return Start.MOUNT_DENIED;
                }
                if (host != null) {
                    entrant.staged = true;
                    place(player, entrant.grid);
                }
                if (run.aborted || player.serverLevel() != level || !eligible(player)
                        || (host != null && player.position().distanceToSqr(entrant.grid.feet()) > PLACEMENT_EPSILON_SQR)) {
                    return Start.MOUNT_DENIED;
                }
                entrant.board = boards.spawn(player, entrant.grid, (mount, rider, sample) ->
                        accept(run, entrant, mount, rider, sample));
                if (entrant.board == null) return Start.MOUNT_DENIED;
                entrant.mountSession = entrant.board.mountSession();
                entrant.anchor = entrant.board.feet();
                if (!entrant.valid(level) || !RaceGate.finite(entrant.anchor)
                        || entrant.anchor.distanceToSqr(entrant.grid.feet()) > PLACEMENT_EPSILON_SQR) return Start.MOUNT_DENIED;
            }
            if (!course.raceGeometryReady(level)) return Start.ORIGINAL_UNAVAILABLE;
            if (run.aborted || run.entrants.stream().anyMatch(entrant -> !entrant.valid(level))) {
                return Start.MOUNT_DENIED;
            }
            run.admitting = false;
        } finally {
            if (run.admitting) rollback(run);
        }
        for (var entrant : run.entrants) send(run, entrant, RaceView.Phase.COUNTDOWN, RaceAttempt.COUNTDOWN_TICKS);
        return Start.STARTED;
    }

    private void rollback(Run run) {
        // Keep the reservation through cleanup so a callback cannot mount onto a partly rolled-back grid.
        for (var entrant : run.entrants) if (entrant.board != null) entrant.board.retire();
        for (var entrant : run.entrants) {
            var player = entrant.player;
            if (entrant.staged && eligible(player) && player.serverLevel() == run.level && !player.isPassenger()
                    && safeStanding(run.level, player, entrant.origin.feet())) place(player, entrant.origin);
        }
        running.remove(run.course.level(), run);
    }

    private void accept(Run run, Entrant entrant, RaceBoard board, ServerPlayer player, RaceBoard.Sample sample) {
        if (running.get(run.course.level()) != run || run.admitting || !run.released || !entrant.valid(run.level)
                || entrant.player != player || entrant.board != board || entrant.recovering || entrant.invalidMotion
                || sample.gameTick() != run.level.getGameTime() || sample.gameTick() <= run.lastTick
                || sample.mountSession() != entrant.mountSession || entrant.sample != null) return;
        entrant.sample = normalized(entrant.anchor, sample);
        entrant.invalidMotion = entrant.sample == null;
    }

    @Nullable
    private static RaceBoard.Sample normalized(Vec3 from, RaceBoard.Sample sample) {
        if (!RaceGate.finite(from) || !RaceGate.finite(sample.feet()) || !Float.isFinite(sample.yaw())
                || sample.motions().size() > 64) return null;
        List<RaceMotion> motions = new ArrayList<>();
        double end = 0;
        for (RaceMotion motion : sample.motions()) {
            if (motion.startFraction() < end || motion.from().distanceToSqr(from) > PLACEMENT_EPSILON_SQR) return null;
            if (motion.startFraction() > end) {
                motions.add(new RaceMotion(from, from, end, motion.startFraction()));
            }
            end = motion.endFraction();
            from = motion.to();
            motions.add(motion);
        }
        if (from.distanceToSqr(sample.feet()) > PLACEMENT_EPSILON_SQR) return null;
        if (end < 1) motions.add(new RaceMotion(from, from, end, 1));
        return new RaceBoard.Sample(sample.gameTick(), sample.mountSession(), sample.yaw(),
                sample.feet(), motions, sample.grounded(), sample.hazard());
    }

    void tick() {
        lobbies.tick();
        for (Run run : List.copyOf(running.values())) {
            if (!run.admitting && running.get(run.course.level()) == run) tick(run);
        }
    }

    private void tick(Run run) {
        if (!run.course.raceGeometryReady(run.level)) {
            for (var entrant : run.entrants) abandon(run, entrant, false);
            retireIfEmpty(run);
            return;
        }
        long now = run.level.getGameTime();
        for (var entrant : run.entrants) {
            if (entrant.active && !entrant.valid(run.level)) abandon(run, entrant, false);
        }
        if (retireIfEmpty(run) || now == run.lastTick) return;
        run.lastTick = now;
        if (!run.released) {
            int remaining = (int) Math.max(0, run.goTick - now);
            if (remaining == 0) run.released = true;
            for (var entrant : run.entrants) {
                if (!entrant.active) continue;
                if (!run.released) send(run, entrant, RaceView.Phase.COUNTDOWN, remaining);
                else if (entrant.board.release(entrant.player, true)) send(run, entrant, RaceView.Phase.RACING, 0);
                else abandon(run, entrant, true);
            }
        } else {
            run.resolving = true;
            try {
                raceTick(run);
            } finally {
                run.resolving = false;
            }
        }
        if (!retireIfEmpty(run)) publish(run);
    }

    private void raceTick(Run run) {
        for (var entrant : run.entrants) {
            if (!entrant.active) continue;
            var sampledFeet = entrant.sample == null ? entrant.anchor : entrant.sample.feet();
            if (entrant.invalidMotion || !RaceGate.finite(entrant.board.feet())
                    || sampledFeet.distanceToSqr(entrant.board.feet()) > PLACEMENT_EPSILON_SQR) {
                abandon(run, entrant, true);
            }
        }
        var riding = run.entrants.stream().filter(entrant -> entrant.active).map(entrant -> entrant.state).toList();
        if (riding.isEmpty()) return;
        var field = run.field();
        run.attempt.advance(riding);
        var effects = new HashMap<Entrant, RaceAttempt.Effect>();
        for (var entrant : run.entrants) {
            if (!entrant.active) continue;
            var sample = entrant.sample;
            entrant.sample = null;
            if (sample != null) entrant.anchor = sample.feet();
            effects.put(entrant, run.attempt.apply(entrant.state, sample));
        }
        // Resolve every sweep before looking at place or awarding. Same-tick finishes use crossing fractions.
        var finishers = run.entrants.stream()
                .filter(entrant -> entrant.valid(run.level) && entrant.state.progress().finished()).toList();
        for (var entrant : finishers) {
            entrant.place = run.attempt.place(entrant.state.progress(), field);
            entrant.active = false;
        }
        var arrivals = new ArrayList<ArrivalOccupancy>();
        try {
            for (var entrant : finishers) finish(run, entrant, arrivals);
        } finally {
            arrivals.forEach(ArrivalOccupancy::close);
        }
        for (var entrant : run.entrants) {
            if (!entrant.active) continue;
            var effect = effects.get(entrant);
            if (run.attempt.elapsed() >= TIME_LIMIT && exit(run, entrant) != null) {
                abandon(run, entrant, true);
            } else if (effect.recover() || entrant.recovering) {
                recover(run, entrant);
            } else {
                if (effect.contact()) entrant.board.scrub(entrant.player, 0.65);
                if (effect.boostTicks() > 0) entrant.board.boost(entrant.player, effect.boostTicks());
            }
            if (entrant.active) send(run, entrant, entrant.recovering ? RaceView.Phase.RECOVERING : RaceView.Phase.RACING, 0);
        }
    }

    private void recover(Run run, Entrant entrant) {
        for (var candidate : run.course.recovery(entrant.state.progress().nextGate(), entrant.anchor)) {
            var fitted = run.course.fitRecoveryPose(run.level, candidate);
            if (fitted == null) continue;
            if (readyForRecovery(run.course, entrant.player, fitted) && entrant.board.recover(entrant.player, fitted)) {
                entrant.anchor = entrant.board.feet();
                if (entrant.recovering && !entrant.board.release(entrant.player, true)) {
                    abandon(run, entrant, true);
                    return;
                }
                entrant.state.recovered(entrant.anchor);
                entrant.recovering = false;
                return;
            }
        }
        // Keep the rider mounted while waiting for one of the checked loaded candidates.
        if (!entrant.recovering && !entrant.board.release(entrant.player, false)) {
            abandon(run, entrant, false);
        } else {
            entrant.recovering = true;
        }
    }

    boolean active(ServerPlayer player) {
        return find(running.get(player.serverLevel().dimension()), player) != null;
    }

    boolean cancel(ServerPlayer player) {
        var run = running.get(player.serverLevel().dimension());
        var entrant = find(run, player);
        if (entrant == null || run.admitting || exit(run, entrant) == null) return false;
        abandon(run, entrant, true);
        retireIfEmpty(run);
        return true;
    }

    void departed(ServerPlayer player) {
        lobbies.departed(player);
        for (Run run : List.copyOf(running.values())) {
            var entrant = find(run, player);
            if (entrant != null) {
                if (run.admitting) run.aborted = true;
                else {
                    abandon(run, entrant, false);
                    retireIfEmpty(run);
                }
            }
        }
    }

    void close() {
        lobbies.close();
        for (Run run : List.copyOf(running.values())) {
            if (run.admitting) run.aborted = true;
            else {
                for (var entrant : run.entrants) abandon(run, entrant, false);
                retireIfEmpty(run);
            }
        }
    }

    @Nullable
    private static Entrant find(@Nullable Run run, ServerPlayer player) {
        if (run != null) {
            for (var entrant : run.entrants) if (entrant.active && entrant.player == player) return entrant;
        }
        return null;
    }

    private boolean retireIfEmpty(Run run) {
        if (run.resolving || run.entrants.stream().anyMatch(entrant -> entrant.active)) return false;
        if (running.remove(run.course.level(), run)) {
            audience.publish(run.level, run.id, run.attempt.elapsed(), List.of(), run.audience);
            if (run.entrants.size() > 1 && run.entrants.stream().anyMatch(entrant -> entrant.place > 0)) {
                standings(run);
            }
        }
        return true;
    }

    private static void standings(Run run) {
        record Row(Component name, RaceProgress progress, int place) {}
        var rows = new ArrayList<Row>();
        for (var entrant : run.entrants) {
            rows.add(new Row(entrant.player.getDisplayName(), entrant.state.progress(), entrant.place));
        }
        var field = run.field();
        for (var rival : run.attempt.rivals()) {
            var progress = rival.progress();
            int place = progress.finished() ? run.attempt.place(progress, field) : 0;
            rows.add(new Row(Component.translatable("command.racmc.rilgar.standings.rival", rival.number() + 1),
                    progress, place));
        }
        rows.sort((a, b) -> {
            if (a.place == 0 || b.place == 0) return Boolean.compare(a.place == 0, b.place == 0);
            return RaceProgress.compare(a.progress, b.progress);
        });
        var message = Component.translatable("command.racmc.rilgar.standings");
        for (var row : rows) {
            message.append("\n").append(row.place == 0
                    ? Component.translatable("command.racmc.rilgar.standings.dnf", row.name)
                    : Component.translatable("command.racmc.rilgar.standings.place", row.place, row.name));
        }
        for (var entrant : run.entrants) {
            var player = entrant.player;
            if (player.serverLevel() == run.level && player.server.getPlayerList().getPlayer(player.getUUID()) == player) {
                player.sendSystemMessage(message);
            }
        }
    }

    private void abandon(Run run, Entrant entrant, boolean placeSafely) {
        if (!entrant.active) return;
        entrant.active = false;
        var player = entrant.player;
        var exit = placeSafely && eligible(player) && player.serverLevel() == run.level ? exit(run, entrant) : null;
        entrant.board.retire();
        if (exit != null && eligible(player) && player.serverLevel() == run.level
                && !player.isPassenger() && safeStanding(run.level, player, exit.feet())) place(player, exit);
        if (player.serverLevel() == run.level) feedback.accept(player, RaceView.closed(run.course.level().location(), run.id));
    }

    private void finish(Run run, Entrant entrant, List<ArrivalOccupancy> arrivals) {
        var player = entrant.player;
        entrant.prize = switch (Rac1BoltLedger.confirmRaceFinish(player, run.id, entrant.place)) {
            case PAID, ALREADY_PAID -> RaceView.Prize.PAID;
            case PENDING -> RaceView.Prize.PENDING;
            case NONE -> RaceView.Prize.NONE;
        };
        var boardExit = boardExit(run, entrant);
        entrant.board.retire();
        if (eligible(player) && player.serverLevel() == run.level && !player.isPassenger()) {
            returnFinisher(run, entrant, boardExit, arrivals);
        }
        if (player.serverLevel() == run.level) send(run, entrant, RaceView.Phase.RESULT, 0);
    }

    private static void returnFinisher(Run run, Entrant entrant, @Nullable RaceCourse.Pose boardExit,
                                       List<ArrivalOccupancy> arrivals) {
        var player = entrant.player;
        if (run.host != null) {
            var spot = run.host.returnSpot(player).orElse(null);
            if (spot != null && placeFinisher(run, player, new RaceCourse.Pose(spot.feet(), spot.yaw()), arrivals)) return;
        }
        for (var pose : courseExits(run, entrant)) {
            if (run.course.ready(run.level, pose) && placeFinisher(run, player, pose, arrivals)) return;
        }
        if (boardExit != null) placeFinisher(run, player, boardExit, arrivals);
    }

    private static boolean placeFinisher(Run run, ServerPlayer player, RaceCourse.Pose pose,
                                         List<ArrivalOccupancy> arrivals) {
        if (!eligible(player) || player.serverLevel() != run.level || player.isPassenger()
                || !safeStanding(run.level, player, pose.feet())) return false;
        var body = player.getDimensions(Pose.STANDING).makeBoundingBox(pose.feet());
        for (var chunk : NovalisTerrainSupport.requiredChunks(body)) {
            if (!run.level.areEntitiesLoaded(chunk.toLong())) return false;
        }
        var reservation = ArrivalOccupancy.reserve(run.level, player, body);
        if (reservation == null) return false;
        // Teleport and result packets can call back inline. Hold earlier destinations until this finish batch drains.
        arrivals.add(reservation);
        place(player, pose);
        return true;
    }

    @Nullable
    private static RaceCourse.Pose exit(Run run, Entrant entrant) {
        var player = entrant.player;
        for (var candidate : courseExits(run, entrant)) {
            if (ready(run.course, player, candidate)) return candidate;
        }
        var boardExit = boardExit(run, entrant);
        return boardExit != null && safeStanding(run.level, player, boardExit.feet()) ? boardExit : null;
    }

    private static List<RaceCourse.Pose> courseExits(Run run, Entrant entrant) {
        var poses = new ArrayList<RaceCourse.Pose>();
        poses.add(run.course.exit());
        poses.addAll(run.course.recovery(entrant.state.progress().nextGate(), entrant.anchor));
        return poses;
    }

    @Nullable
    private static RaceCourse.Pose boardExit(Run run, Entrant entrant) {
        var feet = entrant.board.feet();
        return RaceGate.finite(feet) && !run.course.outOfBounds(feet)
                ? new RaceCourse.Pose(feet, entrant.player.getYRot()) : null;
    }

    private void send(Run run, Entrant entrant, RaceView.Phase phase, int countdownTicks) {
        var progress = entrant.state.progress();
        int laps = run.course.route().laps();
        int milliseconds = (int) Math.round((progress.finished() ? progress.finishTick() : run.attempt.elapsed()) * 50);
        int place = entrant.place > 0 ? entrant.place : run.attempt.place(progress, run.field());
        feedback.accept(entrant.player, new RaceView(run.course.level().location(), run.id, phase, milliseconds,
                Math.min(laps, progress.completedLaps() + 1), laps, place, run.fieldSize, (countdownTicks + 19) / 20,
                RaceView.Warning.valueOf(entrant.state.notice().name()), entrant.prize,
                entrant.prize == RaceView.Prize.NONE ? 0 : Rac1BoltLedger.racePrize(entrant.place), run.host != null));
    }

    private void publish(Run run) {
        var racers = new ArrayList<RaceScene.Racer>();
        for (var entrant : run.entrants) {
            if (entrant.active) {
                racers.add(new RaceScene.Racer(entrant.slot, entrant.board.entityId(), entrant.board.feet(),
                        entrant.board.yaw()));
            }
        }
        for (var rival : run.attempt.rivals()) {
            if (!rival.progress().finished()) {
                racers.add(new RaceScene.Racer(rival.number() + 1, 0, rival.position(), rival.yaw()));
            }
        }
        audience.publish(run.level, run.id, run.attempt.elapsed(), racers, run.audience);
    }

    static boolean eligible(ServerPlayer player) {
        return player.server.isSameThread() && player.isAlive() && !player.isRemoved() && !player.isSpectator()
                && !player.isSleeping() && !player.getAbilities().flying && !player.isFallFlying();
    }

    static boolean canStage(ServerPlayer player) {
        return eligible(player) && !player.isPassenger() && !player.isVehicle() && player.onGround();
    }

    static boolean safeStanding(ServerLevel level, ServerPlayer player, Vec3 feet) {
        var body = player.getDimensions(Pose.STANDING).makeBoundingBox(feet);
        return NovalisTerrainSupport.hasSafeSupport(level, player, body) && arrivalClear(level, player, body);
    }

    private static boolean arrivalClear(ServerLevel level, ServerPlayer player, AABB body) {
        return ArrivalOccupancy.clear(level, player, body)
                && level.getEntities(player, body,
                        entity -> entity != player.getVehicle() && entity.isAlive() && entity.isPickable()).isEmpty();
    }

    private static AABB gridEnvelope(ServerPlayer rider, Vec3 feet) {
        var body = rider.getDimensions(Pose.STANDING).makeBoundingBox(feet);
        return body.minmax(new AABB(feet.x - .39, feet.y, feet.z - .39,
                feet.x + .39, feet.y + 2, feet.z + .39));
    }

    private static boolean ready(RaceCourse course, ServerPlayer player, RaceCourse.Pose pose) {
        return course.ready(player.serverLevel(), pose) && safeStanding(player.serverLevel(), player, pose.feet());
    }

    private static boolean readyForRecovery(RaceCourse course, ServerPlayer player, RaceCourse.Pose pose) {
        var level = player.serverLevel();
        if (!(course instanceof RilgarRaceInstallation) || RilgarTerrain.mesh(level) == null) {
            return ready(course, player, pose);
        }
        // The native board verifies support for the mounted hull before rebasing.
        var body = player.getDimensions(Pose.STANDING).makeBoundingBox(pose.feet());
        return course.ready(level, pose) && NovalisTerrainSupport.hasSafeClearance(level, player, body)
                && arrivalClear(level, player, body);
    }

    private static void place(ServerPlayer player, RaceCourse.Pose pose) {
        var feet = pose.feet();
        player.setYRot(pose.yaw());
        player.teleportTo(feet.x, feet.y, feet.z);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }

    private static final class Run {
        final RaceCourse course;
        final ServerLevel level;
        final UUID id;
        final List<Entrant> entrants;
        final RaceAttempt attempt;
        final RilgarRaceLobby.Host host;
        final long goTick;
        final int fieldSize;
        final Map<ServerPlayer, List<RaceScene.Racer>> audience = new HashMap<>();
        long lastTick;
        boolean admitting = true;
        boolean aborted;
        boolean released;
        boolean resolving;

        Run(RaceCourse course, ServerLevel level, UUID id, List<Entrant> entrants, List<RaceRival> rivals,
            @Nullable RilgarRaceLobby.Host host) {
            this.course = course;
            this.level = level;
            this.id = id;
            this.entrants = List.copyOf(entrants);
            this.host = host;
            attempt = new RaceAttempt(rivals, course);
            lastTick = level.getGameTime();
            goTick = lastTick + RaceAttempt.COUNTDOWN_TICKS;
            fieldSize = entrants.size() + rivals.size();
        }

        List<RaceAttempt.Rider> field() {
            return entrants.stream().filter(entrant -> entrant.active || entrant.place > 0)
                    .map(entrant -> entrant.state).toList();
        }
    }

    private static final class Entrant {
        final ServerPlayer player;
        final RaceAttempt.Rider state;
        final int slot;
        final RaceCourse.Pose grid;
        final RaceCourse.Pose origin;
        RaceBoard board;
        Vec3 anchor;
        int mountSession;
        RaceBoard.Sample sample;
        RaceView.Prize prize = RaceView.Prize.NONE;
        int place;
        boolean active = true;
        boolean staged;
        boolean invalidMotion;
        boolean recovering;

        Entrant(ServerPlayer player, int slot, RaceCourse.Pose grid, RaceRoute route) {
            this.player = player;
            this.slot = slot;
            this.grid = grid;
            origin = new RaceCourse.Pose(player.position(), player.getYRot());
            state = new RaceAttempt.Rider(route);
        }

        boolean valid(ServerLevel level) {
            return active && board != null && eligible(player) && player.serverLevel() == level
                    && board.mountedBy(player) && board.mountSession() == mountSession;
        }
    }
}
