package com.github.giannigr.racmc.presentation.client.swingshot;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;

final class SwingshotFrameHistory {
    private static final int MAX_ACTORS = 512;
    private static final int MAX_CUE_AGE = 3;
    private static final int MAX_FRAME_AGE = 8;
    private static final int RETAIN_TICKS = 40;
    private final Map<UUID, Track> actors = new HashMap<>();

    enum Cue { LAUNCH, LATCH, PULL }

    record Track(SwingshotPresentationFrame last, Vec3 previousHook, long deployTick, long latchTick,
                 long receivedTick) {
        Vec3 hook(float partial) {
            return previousHook.lerp(last.hook(), Math.clamp(partial, 0, 1));
        }
    }

    Cue accept(SwingshotPresentationFrame frame, long worldTick, long localTick) {
        long age = worldTick - frame.serverTick();
        if (age < -MAX_FRAME_AGE || age > MAX_FRAME_AGE) return null;
        var old = actors.get(frame.actor());
        if (old == null && actors.size() >= MAX_ACTORS) return null;
        boolean same = old != null && frame.serial() == old.last().serial();
        if (old != null && (frame.serial() < old.last().serial()
                || same && (old.last().phase() == SwingshotPresentationFrame.Phase.RESET
                || frame.phase().ordinal() < old.last().phase().ordinal()
                || frame.serverTick() < old.last().serverTick()
                || frame.phaseTick() < old.last().phaseTick()
                || frame.hand() != old.last().hand() || frame.swing() != old.last().swing()))) return null;
        boolean edge = !same || frame.phase() != old.last().phase();
        if (!edge && (frame.serverTick() == old.last().serverTick()
                || frame.phaseTick() != old.last().phaseTick())) return null;

        Vec3 previous = same && frame.serverTick() - old.last().serverTick() == 1
                ? old.last().hook() : frame.hook();
        long latch = same ? old.latchTick() : -1;
        if (frame.phase() == SwingshotPresentationFrame.Phase.LATCH) latch = frame.phaseTick();
        if (latch < 0 && (frame.phase() == SwingshotPresentationFrame.Phase.PULL
                || frame.phase() == SwingshotPresentationFrame.Phase.SWING)) latch = frame.phaseTick();
        long deploy = same ? old.deployTick() : frame.phase() == SwingshotPresentationFrame.Phase.FIRE
                ? frame.phaseTick() : -1;
        actors.put(frame.actor(), new Track(frame, previous, deploy, latch, localTick));
        long cueAge = worldTick - frame.phaseTick();
        if (!edge || !frame.cue() || cueAge < -MAX_FRAME_AGE || cueAge > MAX_CUE_AGE) return null;
        return switch (frame.phase()) {
            case FIRE -> Cue.LAUNCH;
            case LATCH -> Cue.LATCH;
            case PULL -> Cue.PULL;
            case SWING, RETRACT, RESET -> null;
        };
    }

    Track track(SwingshotPresentationFrame current) {
        var track = actors.get(current.actor());
        return matches(track, current)
                && current.phase() != SwingshotPresentationFrame.Phase.RESET ? track : null;
    }

    boolean current(SwingshotPresentationFrame frame) {
        return matches(actors.get(frame.actor()), frame);
    }

    private static boolean matches(Track track, SwingshotPresentationFrame frame) {
        return track != null && track.last().serial() == frame.serial()
                && track.last().serverTick() == frame.serverTick() && track.last().phase() == frame.phase();
    }

    void expire(long tick) {
        actors.values().removeIf(track -> tick - track.receivedTick() >= RETAIN_TICKS);
    }

    void clear() {
        actors.clear();
    }
}
