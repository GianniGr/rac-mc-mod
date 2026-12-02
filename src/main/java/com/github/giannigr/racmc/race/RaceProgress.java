package com.github.giannigr.racmc.race;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** The same directional, ordered progress rules for the rider and the course's rivals. */
final class RaceProgress {
    enum Notice { NONE, MISSED_GATE, WRONG_WAY }

    private record Contact(int gate, double fraction, boolean forward) {}

    private final RaceRoute route;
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
        this.route = route;
        this.approachSides = new int[route.gates().size()];
        this.started = !route.startBehindLine();
    }

    void sweep(Vec3 from, Vec3 to, double fromTick, double toTick) {
        if (finished()) return;
        if (!RaceGate.finite(from) || !RaceGate.finite(to)
                || !Double.isFinite(fromTick) || !Double.isFinite(toTick) || toTick <= fromTick) {
            resetSweep();
            return;
        }
        if (fromTick != previousEndTick || !samePoint(from, previousEnd)) resetSweep();
        previousEnd = to;
        previousEndTick = toTick;
        if (samePoint(from, to)) return;

        List<RaceGate> gates = route.gates();
        List<Contact> contacts = new ArrayList<>();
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
            if (gate.withinBounds(from.lerp(to, fraction))) contacts.add(new Contact(i, fraction, departure > 0));
        }
        contacts.sort(Comparator.comparingDouble(Contact::fraction));

        int line = gates.size() - 1;
        double lastCredit = -1;
        for (Contact contact : contacts) {
            double fraction = contact.fraction;
            if (!contact.forward) {
                notice = Notice.WRONG_WAY;
                continue;
            }
            if (contact.gate != (started ? nextGate : line) || fraction <= lastCredit) {
                notice = Notice.MISSED_GATE;
                continue;
            }
            lastCredit = fraction;
            notice = Notice.NONE;
            if (!started) {
                started = true;
            } else if (contact.gate != line) {
                nextGate++;
            } else {
                nextGate = 0;
                if (++completedLaps == route.laps()) {
                    finishTick = Mth.lerp(fraction, fromTick, toTick);
                    break;
                }
            }
        }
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
