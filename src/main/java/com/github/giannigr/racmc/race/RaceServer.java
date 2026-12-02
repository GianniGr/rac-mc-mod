package com.github.giannigr.racmc.race;

import com.github.giannigr.racmc.novalis.terrain.NovalisTerrainSupport;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Server-thread race admission, mount identity and lifetime. One live rider per physical course. */
final class RaceServer {
    enum Start { STARTED, WRONG_COURSE, BUSY, NOT_AT_START, UNSAFE, MOUNT_DENIED }

    private static final int TIME_LIMIT = 20 * 60 * 15;
    private static final double ENTRY_REACH_SQR = 3 * 3;
    private static final double PLACEMENT_EPSILON_SQR = 1e-8;

    private final Map<ResourceKey<Level>, RaceCourse> courses = new HashMap<>();
    private final Map<ResourceKey<Level>, Run> running = new HashMap<>();
    private final RaceBoard.Factory boards;
    private final BiConsumer<ServerPlayer, RaceView> feedback;

    RaceServer(List<RaceCourse> courses, RaceBoard.Factory boards, BiConsumer<ServerPlayer, RaceView> feedback) {
        for (RaceCourse course : courses) {
            if (this.courses.put(course.level(), course) != null) {
                throw new IllegalArgumentException("More than one race for a physical course");
            }
        }
        this.boards = boards;
        this.feedback = feedback;
    }

    Start start(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        RaceCourse course = courses.get(level.dimension());
        if (course == null) return Start.WRONG_COURSE;
        if (running.containsKey(course.level())) return Start.BUSY;
        if (!eligible(player) || player.isPassenger() || player.isVehicle() || !player.onGround()
                || (player.distanceToSqr(course.entry().feet()) > ENTRY_REACH_SQR
                && player.distanceToSqr(course.exit().feet()) > ENTRY_REACH_SQR)
                || player.distanceToSqr(course.start().feet()) > ENTRY_REACH_SQR) return Start.NOT_AT_START;
        if (!safeStanding(level, player, player.position()) || !ready(course, player, course.start())) {
            return Start.UNSAFE;
        }

        Run run = new Run(course, player);
        // The entity join and mount callbacks can run other mods' listeners inline.
        running.put(course.level(), run);
        RaceBoard board;
        try {
            board = boards.spawn(player, course.start(), (mount, rider, sample) -> accept(run, mount, rider, sample));
        } catch (RuntimeException failure) {
            running.remove(course.level(), run);
            throw failure;
        }
        if (board == null || !eligible(player) || player.serverLevel() != level || !board.mountedBy(player)
                || running.get(course.level()) != run) {
            running.remove(course.level(), run);
            if (board != null) board.retire();
            return Start.MOUNT_DENIED;
        }
        run.board = board;
        run.mountSession = board.mountSession();
        run.anchor = board.feet();
        send(run, RaceView.Phase.COUNTDOWN, RaceAttempt.COUNTDOWN_TICKS);
        return Start.STARTED;
    }

    private void accept(Run run, RaceBoard board, ServerPlayer player, RaceBoard.Sample sample) {
        if (running.get(run.course.level()) != run || !run.valid() || run.player != player
                || run.board != board || !run.released || run.recovering || run.invalidMotion
                || sample.gameTick() != run.level.getGameTime() || sample.gameTick() <= run.lastTick
                || sample.mountSession() != run.mountSession || run.sample != null) return;
        run.sample = normalized(run.anchor, sample);
        run.invalidMotion = run.sample == null;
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
        for (Run run : List.copyOf(running.values())) {
            if (run.board != null && running.get(run.course.level()) == run) tick(run);
        }
    }

    private void tick(Run run) {
        if (!run.valid()) {
            end(run, RaceView.Phase.CLOSED, false);
            return;
        }
        long now = run.level.getGameTime();
        if (now == run.lastTick) return;
        run.lastTick = now;
        if (!run.released && now < run.goTick) {
            send(run, RaceView.Phase.COUNTDOWN, (int) (run.goTick - now));
            return;
        }
        if (!run.released) {
            if (!run.board.release(run.player, true)) {
                end(run, RaceView.Phase.CLOSED, true);
                return;
            }
            run.released = true;
            send(run, RaceView.Phase.RACING, 0);
            return;
        }
        Vec3 sampledFeet = run.sample == null ? run.anchor : run.sample.feet();
        if (run.invalidMotion || !RaceGate.finite(run.board.feet())
                || sampledFeet.distanceToSqr(run.board.feet()) > PLACEMENT_EPSILON_SQR) {
            end(run, RaceView.Phase.CLOSED, true);
            return;
        }
        var sample = run.sample;
        run.sample = null;
        if (sample != null) run.anchor = sample.feet();
        var effect = run.attempt.tick(sample);
        if (run.attempt.player().finished()) {
            end(run, RaceView.Phase.RESULT, true);
            return;
        }
        if (run.attempt.elapsed() >= TIME_LIMIT && exit(run) != null) {
            end(run, RaceView.Phase.CLOSED, true);
            return;
        }
        if (effect.recover() || run.recovering) {
            recover(run);
        } else {
            if (effect.contact()) run.board.scrub(run.player, 0.65);
            if (effect.boostTicks() > 0) run.board.boost(run.player, effect.boostTicks());
        }
        if (running.get(run.course.level()) == run) {
            send(run, run.recovering ? RaceView.Phase.RECOVERING : RaceView.Phase.RACING, 0);
        }
    }

    private void recover(Run run) {
        for (RaceCourse.Pose pose : run.course.recovery(run.attempt.player().nextGate(), run.anchor)) {
            if (ready(run.course, run.player, pose)
                    && run.board.recover(run.player, pose)) {
                run.anchor = run.board.feet();
                if (run.recovering && !run.board.release(run.player, true)) {
                    end(run, RaceView.Phase.CLOSED, true);
                    return;
                }
                run.attempt.recovered(pose);
                run.recovering = false;
                return;
            }
        }
        // No recovery spot was loaded and clear. Park a falling mount instead of generating terrain or
        // dropping the player into the void. Recheck only the same bounded course-authored candidates.
        if (!run.recovering && !run.board.release(run.player, false)) {
            end(run, RaceView.Phase.CLOSED, false);
        } else {
            run.recovering = true;
        }
    }

    boolean active(ServerPlayer player) {
        Run run = running.get(player.serverLevel().dimension());
        return run != null && run.player == player;
    }

    boolean cancel(ServerPlayer player) {
        Run run = running.get(player.serverLevel().dimension());
        if (run == null || run.player != player || run.board == null || exit(run) == null) return false;
        end(run, RaceView.Phase.CLOSED, true);
        return true;
    }

    void departed(ServerPlayer player) {
        for (Run run : List.copyOf(running.values())) {
            if (run.player == player) end(run, RaceView.Phase.CLOSED, false);
        }
    }

    void close() {
        for (Run run : List.copyOf(running.values())) end(run, RaceView.Phase.CLOSED, false);
    }

    private void end(Run run, RaceView.Phase phase, boolean placeSafely) {
        if (!running.remove(run.course.level(), run)) return;
        RaceCourse.Pose exit = placeSafely && eligible(run.player) && run.player.serverLevel() == run.level
                ? exit(run) : null;
        if (run.board != null) run.board.retire();
        if (exit != null && eligible(run.player) && run.player.serverLevel() == run.level
                && !run.player.isPassenger() && ready(run.course, run.player, exit)) {
            Vec3 feet = exit.feet();
            run.player.setYRot(exit.yaw());
            run.player.teleportTo(feet.x, feet.y, feet.z);
            run.player.setDeltaMovement(Vec3.ZERO);
            run.player.resetFallDistance();
        }
        if (phase == RaceView.Phase.RESULT) send(run, phase, 0);
        else feedback.accept(run.player, RaceView.closed(run.course.level().location()));
    }

    @Nullable
    private static RaceCourse.Pose exit(Run run) {
        var exit = run.course.exit();
        if (ready(run.course, run.player, exit)) return exit;
        for (RaceCourse.Pose candidate : run.course.recovery(run.attempt.player().nextGate(), run.anchor)) {
            if (ready(run.course, run.player, candidate)) return candidate;
        }
        if (run.board != null && RaceGate.finite(run.board.feet()) && !run.course.outOfBounds(run.board.feet())
                && safeStanding(run.level, run.player, run.board.feet())) {
            return new RaceCourse.Pose(run.board.feet(), run.player.getYRot());
        }
        return null;
    }

    private void send(Run run, RaceView.Phase phase, int countdownTicks) {
        RaceProgress progress = run.attempt.player();
        int laps = run.course.route().laps();
        var rivalViews = new ArrayList<RaceView.Rival>();
        if (phase != RaceView.Phase.RESULT) {
            for (RaceRival rival : run.attempt.rivals()) {
                if (!rival.progress().finished() && run.player.distanceToSqr(rival.position()) <= 80 * 80) {
                    rivalViews.add(new RaceView.Rival(rival.number(), rival.position(), rival.yaw(),
                            phase != RaceView.Phase.COUNTDOWN && rival.boosting(run.attempt.elapsed())));
                }
            }
        }
        int milliseconds = (int) Math.round((progress.finished() ? progress.finishTick() : run.attempt.elapsed()) * 50);
        feedback.accept(run.player, new RaceView(run.course.level().location(), phase, milliseconds,
                Math.min(laps, progress.completedLaps() + 1), laps, run.attempt.place(),
                1 + run.attempt.rivals().size(), (countdownTicks + 19) / 20,
                RaceView.Warning.valueOf(run.attempt.notice().name()), rivalViews));
    }

    static boolean eligible(ServerPlayer player) {
        return player.server.isSameThread() && player.isAlive() && !player.isRemoved() && !player.isSpectator()
                && !player.isSleeping() && !player.getAbilities().flying && !player.isFallFlying();
    }

    static boolean safeStanding(ServerLevel level, ServerPlayer player, Vec3 feet) {
        var body = player.getDimensions(Pose.STANDING).makeBoundingBox(feet);
        return NovalisTerrainSupport.hasSafeSupport(level, player, body)
                && level.getEntities(player, body,
                        entity -> entity != player.getVehicle() && entity.isAlive() && entity.isPickable()).isEmpty();
    }

    private static boolean ready(RaceCourse course, ServerPlayer player, RaceCourse.Pose pose) {
        return course.ready(player.serverLevel(), pose) && safeStanding(player.serverLevel(), player, pose.feet());
    }

    private static final class Run {
        final RaceCourse course;
        final ServerPlayer player;
        final ServerLevel level;
        final RaceAttempt attempt;
        final long goTick;
        long lastTick;
        RaceBoard board;
        Vec3 anchor;
        int mountSession;
        RaceBoard.Sample sample;
        boolean invalidMotion;
        boolean released;
        boolean recovering;

        Run(RaceCourse course, ServerPlayer player) {
            this.course = course;
            this.player = player;
            level = player.serverLevel();
            attempt = new RaceAttempt(course);
            lastTick = level.getGameTime();
            goTick = lastTick + RaceAttempt.COUNTDOWN_TICKS;
        }

        boolean valid() {
            return board != null && eligible(player) && player.serverLevel() == level
                    && board.mountedBy(player) && board.mountSession() == mountSession;
        }
    }
}
