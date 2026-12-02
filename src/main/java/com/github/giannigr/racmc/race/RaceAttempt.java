package com.github.giannigr.racmc.race;

import java.util.List;

/** Race-only state. It consumes resolved movement; mount and world lifecycle stay with RaceServer. */
final class RaceAttempt {
    static final int COUNTDOWN_TICKS = 60;
    private static final int WRONG_WAY_RECOVERY_TICKS = 60;
    private static final int WRONG_WAY_WARNING_TICKS = 40;
    private static final int CONTACT_COOLDOWN_TICKS = 10;

    private final RaceCourse course;
    private final RaceProgress player;
    private final List<RaceRival> rivals;
    private long elapsed;
    private long nextPickup;
    private long nextContact;
    private int wrongWayTicks;
    private boolean airborne;

    RaceAttempt(RaceCourse course) {
        this.course = course;
        player = new RaceProgress(course.route());
        rivals = course.rivals().stream().map(lane -> new RaceRival(lane, course.route())).toList();
    }

    record Effect(boolean recover, boolean contact, int boostTicks) {}

    Effect tick(RaceBoard.Sample sample) {
        elapsed++;
        if (sample == null) {
            for (RaceRival rival : rivals) rival.tick(elapsed, ahead(rival), course.pickups());
            return new Effect(false, false, 0);
        }
        airborne = !sample.landed() && (airborne || sample.jumped());
        boolean falling = course.outOfBounds(sample.feet());
        boolean contact = false;
        for (RaceRival rival : rivals) {
            List<RaceMotion> motion = rival.tick(elapsed, ahead(rival), course.pickups());
            if (!falling && elapsed >= nextContact && intersects(sample.motions(), motion)) contact = true;
        }
        if (falling) return new Effect(true, false, 0);

        for (RaceMotion motion : sample.motions()) {
            player.sweep(motion.from(), motion.to(), elapsed - 1 + motion.startFraction(),
                    elapsed - 1 + motion.endFraction());
        }
        if (player.finished()) return new Effect(false, false, 0);
        boolean reversed = course.route().legs().get(player.nextGate()).facesBackward(sample.feet(), sample.yaw());
        wrongWayTicks = !airborne && reversed ? wrongWayTicks + 1 : 0;
        if (wrongWayTicks > WRONG_WAY_RECOVERY_TICKS) return new Effect(true, false, 0);
        if (contact) nextContact = elapsed + CONTACT_COOLDOWN_TICKS;
        return new Effect(false, contact, pickup(sample.motions()));
    }

    void recovered(RaceCourse.Pose pose) {
        player.recovered(pose.feet());
        airborne = false;
        wrongWayTicks = 0;
    }

    private int pickup(List<RaceMotion> motion) {
        if (elapsed < nextPickup) return 0;
        for (RacePickup pickup : course.pickups()) {
            if (pickup.playerTouches(motion, airborne)) {
                nextPickup = elapsed + pickup.cooldownTicks();
                return pickup.playerBoostTicks();
            }
        }
        return 0;
    }

    private boolean ahead(RaceRival rival) {
        return RaceProgress.compare(rival.progress(), player) < 0;
    }

    private static boolean intersects(List<RaceMotion> player, List<RaceMotion> rival) {
        for (RaceMotion rider : player) {
            for (RaceMotion opponent : rival) {
                if (rider.contacts(opponent, 0.8, 0.9)) return true;
            }
        }
        return false;
    }

    int place() {
        return 1 + (int) rivals.stream().filter(this::ahead).count();
    }

    RaceProgress.Notice notice() {
        return wrongWayTicks > WRONG_WAY_WARNING_TICKS ? RaceProgress.Notice.WRONG_WAY : player.notice();
    }

    RaceProgress player() { return player; }
    List<RaceRival> rivals() { return rivals; }
    long elapsed() { return elapsed; }
}
