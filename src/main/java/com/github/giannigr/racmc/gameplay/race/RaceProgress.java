package com.github.giannigr.racmc.gameplay.race;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** The same directional, ordered progress rules for the rider and the course's rivals. */
final class RaceProgress {
    enum Notice { NONE, MISSED_GATE, WRONG_WAY }

    private record Contact(int gate, double tick, boolean forward, boolean withinBounds) {}

    private final RaceRoute route;
    private final double halfWidth;
    private final int[] approachSides;
    private Vec3 previousEnd;
    private double previousEndTick;
    private int completedLaps;
    private int nextGate;
    private boolean started;
    private double fractionToGate;
    private double finishTick = Double.POSITIVE_INFINITY;
    private Notice notice = Notice.NONE;

    RaceProgress(RaceRoute route) {
        this(route, 0);
    }

    RaceProgress(RaceRoute route, double halfWidth) {
        this.route = route;
        this.halfWidth = halfWidth;
        this.approachSides = new int[route.gates().size()];
        this.started = !route.startBehindLine();
    }

    void sweep(Vec3 from, Vec3 to, double fromTick, double toTick) {
        var contacts = new Contact[approachSides.length];
        if (collect(from, to, fromTick, toTick, contacts)) {
            credit(contacts);
            updateRank(to);
        }
    }

    void sweepTick(List<RaceMotion> motions, long fromTick) {
        var contacts = new Contact[approachSides.length];
        boolean moved = false;
        for (RaceMotion motion : motions) {
            moved |= collect(motion.from(), motion.to(), fromTick + motion.startFraction(),
                    fromTick + motion.endFraction(), contacts);
        }
        credit(contacts);
        if (moved) updateRank(motions.getLast().to());
    }

    private boolean collect(Vec3 from, Vec3 to, double fromTick, double toTick, Contact[] contacts) {
        if (finished()) return false;
        if (!RaceGate.finite(from) || !RaceGate.finite(to)
                || !Double.isFinite(fromTick) || !Double.isFinite(toTick) || toTick <= fromTick) {
            resetSweep();
            return false;
        }
        if (fromTick != previousEndTick || !samePoint(from, previousEnd)) {
            credit(contacts);
            Arrays.fill(contacts, null);
            resetSweep();
            if (finished()) return false;
        }
        previousEnd = to;
        previousEndTick = toTick;
        if (samePoint(from, to)) return false;

        List<RaceGate> gates = route.gates();
        for (int i = 0; i < gates.size(); i++) {
            RaceGate gate = gates.get(i);
            double before = gate.signedDistance(from);
            double after = gate.signedDistance(to);
            int approach = before == 0 ? approachSides[i] : side(before);
            int departure = side(after);
            approachSides[i] = departure == 0 ? approach : 0;
            if (departure == 0 || approach != -departure) continue;

            // Through a run of coplanar pieces, credit at departure, at the same time and
            // point as an ordinary split sweep. Merely touching and returning never crosses.
            double fraction = before == 0 ? 0 : before / (before - after);
            // Axis-separated collision can straddle a diagonal gate and return in the same
            // tick. Cancel that pair even if one of its intersections was outside the opening.
            contacts[i] = contacts[i] == null
                    ? new Contact(i, Mth.lerp(fraction, fromTick, toTick), departure > 0,
                            gate.withinBounds(from.lerp(to, fraction), halfWidth))
                    : null;
        }
        return true;
    }

    private void credit(Contact[] contacts) {
        var crossings = new ArrayList<Contact>();
        for (Contact contact : contacts) {
            if (contact != null && contact.withinBounds) crossings.add(contact);
        }
        crossings.sort(Comparator.comparingDouble(Contact::tick));

        int line = route.gates().size() - 1;
        double lastCredit = Double.NEGATIVE_INFINITY;
        for (Contact contact : crossings) {
            if (!contact.forward) {
                notice = Notice.WRONG_WAY;
                continue;
            }
            if (contact.gate != (started ? nextGate : line) || contact.tick <= lastCredit) {
                notice = Notice.MISSED_GATE;
                continue;
            }
            lastCredit = contact.tick;
            notice = Notice.NONE;
            if (!started) {
                started = true;
            } else if (contact.gate != line) {
                nextGate++;
            } else {
                nextGate = 0;
                if (++completedLaps == route.laps()) {
                    finishTick = contact.tick;
                    break;
                }
            }
        }
    }

    private void updateRank(Vec3 to) {
        fractionToGate = started && !finished() ? route.legs().get(nextGate).progress(to) : 0;
    }

    void recovered(Vec3 position) {
        // Repositioning does not go through sweep(): leaving the riding surface cannot award progress.
        resetSweep();
        fractionToGate = started ? route.legs().get(nextGate).progress(position) : 0;
        notice = Notice.NONE;
    }

    private void resetSweep() {
        previousEnd = null;
        Arrays.fill(approachSides, 0);
    }

    private static boolean samePoint(Vec3 point, Vec3 other) {
        return other != null && point.x == other.x && point.y == other.y && point.z == other.z;
    }

    private static int side(double distance) {
        return distance < 0 ? -1 : distance > 0 ? 1 : 0;
    }

    int completedLaps() { return completedLaps; }
    int nextGate() { return started ? nextGate : route.gates().size() - 1; }
    Notice notice() { return notice; }
    boolean finished() { return completedLaps == route.laps(); }
    double finishTick() { return finishTick; }

    static int compare(RaceProgress first, RaceProgress second) {
        if (first.finished() || second.finished()) return Double.compare(first.finishTick, second.finishTick);
        int gateOrder = Integer.compare(second.creditedGates(), first.creditedGates());
        return gateOrder != 0 ? gateOrder : Double.compare(second.fractionToGate, first.fractionToGate);
    }

    private int creditedGates() {
        int startingLine = route.startBehindLine() && started ? 1 : 0;
        return startingLine + completedLaps * route.gates().size() + nextGate;
    }
}
