package com.github.giannigr.racmc.gameplay.movers.platform;

import net.minecraft.nbt.CompoundTag;

/** Persistent progress in an authored path. A rejected step never consumes travel distance. */
record PlatformMotion(double progress, int direction, int ticksLeft, boolean armed, double speed) {
    static PlatformMotion atHome(PlatformRoute route) {
        boolean atFarStop = route.startsAtFarStop();
        return new PlatformMotion(atFarStop ? 1 : 0, 0, route.dwellTicks(), atFarStop, 0);
    }

    static PlatformMotion load(CompoundTag tag, PlatformRoute route) {
        double progress = tag.getDouble("Progress");
        int direction = tag.getInt("Direction");
        int wait = tag.getInt("Wait");
        if (!(progress >= 0 && progress <= 1) || Math.abs((long) direction) > 1
                || wait < 0 || wait > Math.max(route.dwellTicks(), route.obstructedTicks())
                || (direction == 0 && progress != 0 && progress != 1)
                || (direction > 0 && progress == 1) || (direction < 0 && progress == 0)) {
            return atHome(route);
        }
        // Ramp up from rest after a save/restart, just as after a blocked sweep.
        return new PlatformMotion(progress, direction, wait, tag.getBoolean("Armed"), 0);
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        tag.putDouble("Progress", progress);
        tag.putInt("Direction", direction);
        tag.putInt("Wait", ticksLeft);
        tag.putBoolean("Armed", armed);
        return tag;
    }

    boolean atFarStop() {
        return progress == 1;
    }

    PlatformMotion demand(PlatformRoute route, boolean rearm, boolean boarding, boolean called) {
        boolean request = called || armed && boarding;
        if (ticksLeft > 0) {
            if (direction == 0 && !route.cyclic() && request) {
                return new PlatformMotion(progress, atFarStop() ? -1 : 1, ticksLeft - 1, false, 0);
            }
            return new PlatformMotion(progress, direction, ticksLeft - 1, armed, speed);
        }
        if (direction != 0) {
            return !route.cyclic() && rearm && !armed
                    ? new PlatformMotion(progress, direction, 0, true, speed) : this;
        }
        if (route.cyclic() || request) {
            return new PlatformMotion(progress, atFarStop() ? -1 : 1, 0, false, 0);
        }
        return rearm && !armed ? new PlatformMotion(progress, 0, 0, true, 0) : this;
    }

    PlatformMotion advance(PlatformRoute route) {
        double fullSpeed = 1.0 / route.travelTicks();
        double nextSpeed = route.rampTicks() == 0 ? fullSpeed
                : Math.min(fullSpeed, speed + fullSpeed / route.rampTicks());
        double next = Math.clamp(progress + direction * nextSpeed, 0, 1);
        if (next < 1E-9 || next > 1 - 1E-9) {
            return new PlatformMotion(Math.round(next), 0, route.dwellTicks(), armed, 0);
        }
        return new PlatformMotion(next, direction, 0, armed, nextSpeed);
    }

    PlatformMotion blocked(PlatformRoute route) {
        return new PlatformMotion(progress, direction, route.obstructedTicks(), armed, 0);
    }
}
