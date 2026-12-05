package com.github.giannigr.racmc.gameplay.race;

import com.github.giannigr.racmc.gameplay.hoverboard.Rac1Hoverboard;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** One timeline and rival field. Each rider independently consumes collision-resolved movement. */
final class RaceAttempt {
    static final int COUNTDOWN_TICKS = 60;
    private static final int WRONG_WAY_RECOVERY_TICKS = 60;
    private static final int WRONG_WAY_WARNING_TICKS = 40;
    private static final int CONTACT_COOLDOWN_TICKS = 10;

    private final RaceCourse course;
    private final List<RaceRival> rivals;
    private List<RaceMotion> rivalMotion = List.of();
    private long elapsed;

    RaceAttempt(RaceCourse course, List<RaceRival.Lane> lanes) {
        this(lanes.stream().map(lane -> new RaceRival(lane, course.route())).toList(), course);
    }

    RaceAttempt(List<RaceRival> rivals, RaceCourse course) {
        this.course = course;
        this.rivals = List.copyOf(rivals);
    }

    record Effect(boolean recover, boolean contact, int boostTicks) {}
    record Finish(int place, RaceCourse.FinishPolicy policy) {
        RaceCourse.Payout award(ServerPlayer rider, UUID runId) {
            return policy.award(rider, runId, place);
        }
    }

    void advance(List<Rider> riders) {
        elapsed++;
        // All rivals see the same pre-tick reference. Solo retains the original pacing rule.
        var leader = riders.stream().map(Rider::progress).min(RaceProgress::compare).orElseThrow();
        var motions = new ArrayList<RaceMotion>();
        for (RaceRival rival : rivals) {
            motions.addAll(rival.tick(elapsed, RaceProgress.compare(rival.progress(), leader) < 0, course.pickups()));
        }
        rivalMotion = motions;
    }

    Effect apply(Rider rider, @Nullable RaceBoard.Sample sample) {
        if (sample == null) return new Effect(false, false, 0);
        if (sample.hazard() || course.outOfBounds(sample.feet())) return new Effect(true, false, 0);

        var progress = rider.progress;
        progress.sweepTick(sample.motions(), elapsed - 1);
        if (progress.finished()) return new Effect(false, false, 0);
        boolean reversed = sample.grounded()
                && course.route().facesBackward(progress.nextGate(), sample.feet(), sample.yaw());
        rider.wrongWayTicks = reversed ? rider.wrongWayTicks + 1 : 0;
        if (rider.wrongWayTicks > WRONG_WAY_RECOVERY_TICKS) return new Effect(true, false, 0);

        boolean contact = elapsed >= rider.nextContact && intersects(sample.motions(), rivalMotion);
        if (contact) rider.nextContact = elapsed + CONTACT_COOLDOWN_TICKS;
        return new Effect(false, contact, pickup(rider, sample.motions(), sample.grounded()));
    }

    int place(RaceProgress progress, List<Rider> field) {
        return 1 + (int) (field.stream().filter(other -> RaceProgress.compare(other.progress, progress) < 0).count()
                + rivals.stream().filter(rival -> RaceProgress.compare(rival.progress(), progress) < 0).count());
    }

    @Nullable Finish finish(Rider rider, List<Rider> field) {
        if (!rider.progress.finished() || !field.contains(rider)) return null;
        return new Finish(place(rider.progress, field), course.finishPolicy());
    }

    private int pickup(Rider rider, List<RaceMotion> motion, boolean grounded) {
        if (elapsed < rider.nextPickup) return 0;
        for (RacePickup pickup : course.pickups()) {
            if (pickup.playerTouches(motion, !grounded)) {
                rider.nextPickup = elapsed + pickup.cooldownTicks();
                return pickup.playerBoostTicks();
            }
        }
        return 0;
    }

    private static boolean intersects(List<RaceMotion> player, List<RaceMotion> rival) {
        for (RaceMotion rider : player) {
            for (RaceMotion opponent : rival) {
                if (rider.contacts(opponent, 0.8, 0.9)) return true;
            }
        }
        return false;
    }

    List<RaceRival> rivals() { return rivals; }
    long elapsed() { return elapsed; }

    static final class Rider {
        private final RaceProgress progress;
        private long nextPickup;
        private long nextContact;
        private int wrongWayTicks;

        Rider(RaceRoute route) {
            progress = new RaceProgress(route, Rac1Hoverboard.BOARD_WIDTH * .5);
        }

        void recovered(Vec3 feet) {
            progress.recovered(feet);
            wrongWayTicks = 0;
        }

        RaceProgress.Notice notice() {
            return wrongWayTicks > WRONG_WAY_WARNING_TICKS ? RaceProgress.Notice.WRONG_WAY : progress.notice();
        }

        RaceProgress progress() { return progress; }
    }
}
