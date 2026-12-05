package com.github.giannigr.racmc.gameplay.race;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** A server-run rival: launch lane, fitted race rail, and rate changes from the course's pace rules. */
final class RaceRival {
    record Point(Vec3 feet, boolean airborne) {
        Point {
            if (!RaceGate.finite(feet)) throw new IllegalArgumentException("Invalid rival rail point");
        }
    }

    record Pace(double base, double boost, double airborne, int boostTicks, int earlyTicks,
                double earlyBonus, double aheadAdjustment, double behindAdjustment,
                double acceleration, double braking, double boostAcceleration) {
        double approach(double speed, long elapsed, boolean inAir, boolean ahead, int pickupTicks) {
            if (elapsed < boostTicks || pickupTicks > 0) {
                return speed + Mth.clamp(boost - speed, -boostAcceleration, boostAcceleration);
            }
            double target = (inAir ? airborne : base) + (elapsed < earlyTicks ? earlyBonus : 0)
                    + (ahead ? aheadAdjustment : behindAdjustment);
            return speed + Mth.clamp(target - speed, -braking, acceleration);
        }
    }

    record Lane(int number, float yaw, List<Point> launch, List<Point> circuit, Pace pace) {
        Lane {
            launch = List.copyOf(launch);
            circuit = List.copyOf(circuit);
            if (number < 0 || !Float.isFinite(yaw) || launch.isEmpty() || circuit.size() < 3
                    || launch.getLast().feet.distanceToSqr(circuit.getFirst().feet) > 1e-8) {
                throw new IllegalArgumentException("Invalid rival lane");
            }
        }
    }

    private final @Nullable Lane lane;
    private final @Nullable OriginalRivalMotion original;
    private final int number;
    private final Pace pace;
    private final RaceProgress progress;
    private boolean launching = true;
    private boolean airborne;
    private int waypoint = 1;
    private int pickupTicks;
    private long nextPickup;
    private Vec3 position;
    private float yaw;
    private double speed;

    RaceRival(Lane lane, RaceRoute route) {
        this.lane = lane;
        original = null;
        number = lane.number;
        pace = lane.pace;
        progress = new RaceProgress(route);
        position = lane.launch.getFirst().feet;
        yaw = lane.yaw;
    }

    RaceRival(int number, Pace pace, OriginalRivalMotion original, RaceRoute route) {
        lane = null;
        this.original = original;
        this.number = number;
        this.pace = pace;
        progress = new RaceProgress(route);
        position = original.feet();
        yaw = original.yaw();
    }

    int number() { return number; }
    Vec3 position() { return position; }
    float yaw() { return yaw; }
    RaceProgress progress() { return progress; }

    RaceCourse.Pose stagingPose(RaceCourse.Pose nativePose) {
        return original == null ? nativePose : new RaceCourse.Pose(position, yaw);
    }

    List<RaceMotion> tick(long elapsed, boolean ahead, List<RacePickup> pickups) {
        if (progress.finished()) return List.of();
        List<RaceMotion> pieces = original != null ? moveOriginal(original, elapsed) : moveNative(lane, elapsed);
        if (elapsed >= pace.boostTicks && elapsed >= nextPickup) {
            for (RacePickup pickup : pickups) {
                if (pickup.rivalTouches(pieces, airborne)) {
                    pickupTicks = Math.min(1200, pickupTicks + pickup.rivalBoostTicks());
                    nextPickup = elapsed + pickup.cooldownTicks();
                    break;
                }
            }
        }
        if (pickupTicks > 0) pickupTicks--;
        speed = pace.approach(speed, elapsed, airborne, ahead, pickupTicks);
        return pieces;
    }

    private List<RaceMotion> moveOriginal(OriginalRivalMotion motion, long elapsed) {
        if (motion.recoverBelowRoute()) progress.recovered(motion.feet());
        var pieces = new ArrayList<RaceMotion>(OriginalRivalMotion.STEPS);
        for (int step = 0; step < OriginalRivalMotion.STEPS; step++) {
            var from = motion.feet();
            double start = step / (double) OriginalRivalMotion.STEPS;
            double end = (step + 1.0) / OriginalRivalMotion.STEPS;
            var seam = motion.step(speed / OriginalRivalMotion.STEPS);
            var to = motion.feet();
            if (seam != null) {
                double before = seam.subtract(from).horizontalDistance();
                double after = to.subtract(seam).horizontalDistance();
                // A vertical lift or drop still needs its own interval in the accepted path.
                double weight = before > 0 && after > 0 ? before / to.subtract(from).horizontalDistance()
                        : from.distanceTo(seam) / (from.distanceTo(seam) + seam.distanceTo(to));
                double split = Mth.lerp(weight, start, end);
                if (split > start && split < end) {
                    pieces.add(new RaceMotion(from, seam, start, split));
                    from = seam;
                    start = split;
                }
            }
            pieces.add(new RaceMotion(from, to, start, end));
        }
        progress.sweepTick(pieces, elapsed - 1);
        position = motion.feet();
        yaw = motion.yaw();
        airborne = motion.airborne();
        if (progress.finished()) {
            double finish = progress.finishTick() - (elapsed - 1);
            pieces.removeIf(piece -> piece.startFraction() >= finish);
            if (!pieces.isEmpty()) {
                var last = pieces.getLast();
                if (last.endFraction() > finish) {
                    position = last.from().lerp(last.to(),
                            (finish - last.startFraction()) / (last.endFraction() - last.startFraction()));
                    pieces.set(pieces.size() - 1, new RaceMotion(last.from(), position, last.startFraction(), finish));
                }
            }
        }
        return pieces;
    }

    private List<RaceMotion> moveNative(Lane lane, long elapsed) {
        if (speed == 0) {
            progress.sweep(position, position, elapsed - 1, elapsed);
            return List.of(RaceMotion.stopped(position));
        }
        List<RaceMotion> pieces = new ArrayList<>();
        double budget = speed;
        int remainingPoints = lane.launch.size() + lane.circuit.size();
        while (budget > 1e-9 && remainingPoints-- > 0 && !progress.finished()) {
            if (launching && waypoint >= lane.launch.size()) {
                launching = false;
                waypoint = 1;
            }
            Point target = (launching ? lane.launch : lane.circuit).get(waypoint);
            Vec3 delta = target.feet.subtract(position);
            double distance = delta.horizontalDistance();
            if (distance < 1e-9) distance = delta.length();
            double traveled = Math.min(budget, distance);
            double from = 1 - budget / speed;
            budget -= traveled;
            double to = 1 - budget / speed;
            if (distance > 1e-9 && to > from) {
                Vec3 end = traveled == distance ? target.feet : position.add(delta.scale(traveled / distance));
                airborne = target.airborne;
                if (delta.horizontalDistanceSqr() > 0) {
                    yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
                }
                progress.sweep(position, end, elapsed - 1 + from, elapsed - 1 + to);
                if (progress.finished()) {
                    double finish = progress.finishTick() - elapsed + 1;
                    end = position.lerp(end, Mth.clamp((finish - from) / (to - from), 0, 1));
                    to = finish;
                }
                if (to > from) pieces.add(new RaceMotion(position, end, from, to));
                position = end;
            }
            if (traveled == distance) {
                if (launching) waypoint++;
                else waypoint = (waypoint + 1) % lane.circuit.size();
            }
        }
        double lastFraction = pieces.isEmpty() ? 0 : pieces.getLast().endFraction();
        if (!progress.finished() && lastFraction < 1) {
            progress.sweep(position, position, elapsed - 1 + lastFraction, elapsed);
        }
        return pieces;
    }
}
