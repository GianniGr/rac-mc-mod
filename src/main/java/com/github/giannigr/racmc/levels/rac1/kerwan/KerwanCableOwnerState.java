package com.github.giannigr.racmc.levels.rac1.kerwan;

import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableNetwork.Update;

/** Client ordering for one local player incarnation. A vanilla position packet closes the current ride. */
public final class KerwanCableOwnerState {
    private int teleport = -1;
    private long epoch;
    private long step = -1;

    public boolean active() {
        return step >= 0;
    }

    public void baseline(int id) {
        teleport = id;
        step = -1;
    }

    public boolean accept(Update update) {
        if (teleport < 0 || update.entryTeleport() != teleport
                || !Double.isFinite(update.feet().lengthSqr()) || !Double.isFinite(update.velocity().lengthSqr())
                || (update.phase() != KerwanCablePose.GRAB && update.phase() != KerwanCablePose.SLIDE)) return false;
        if (update.step() == 0) {
            if (active() || update.epoch() <= epoch || update.phase() != KerwanCablePose.GRAB) return false;
            epoch = update.epoch();
        } else if (!active() || update.epoch() != epoch || update.step() <= step) {
            return false;
        }
        step = update.step();
        return true;
    }
}
