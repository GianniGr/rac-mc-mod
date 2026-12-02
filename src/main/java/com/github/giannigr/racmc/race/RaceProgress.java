package com.github.giannigr.racmc.race;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** The same directional, ordered progress rules for the rider and the course's rivals. */
final class RaceProgress {
    enum Notice { NONE, MISSED_GATE, WRONG_WAY }

    private record Contact(int gate, RaceGate.Crossing crossing) {}

    private final RaceRoute route;
    private int completedLaps;
    private int nextGate;
    private boolean started;
    private double fractionToGate;
    private double finishTick = Double.POSITIVE_INFINITY;
    private Notice notice = Notice.NONE;

    RaceProgress(RaceRoute route) {
        this.route = route;
        this.started = !route.startBehindLine();
    }

    void sweep(Vec3 from, Vec3 to, double fromTick, double toTick) {
        if (finished() || !RaceGate.finite(from) || !RaceGate.finite(to) || from.equals(to)) return;
        List<RaceGate> gates = route.gates();
        List<Contact> contacts = new ArrayList<>();
        for (int i = 0; i < gates.size(); i++) {
            RaceGate.Crossing crossing = gates.get(i).crossing(from, to);
            if (crossing != null) contacts.add(new Contact(i, crossing));
        }
        contacts.sort(Comparator.comparingDouble(contact -> contact.crossing.fraction()));

        int line = gates.size() - 1;
        double lastCredit = -1;
        for (Contact contact : contacts) {
            double fraction = contact.crossing.fraction();
            if (!contact.crossing.forward()) {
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
        fractionToGate = started ? route.legs().get(nextGate).progress(position) : 0;
        notice = Notice.NONE;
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
