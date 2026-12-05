package com.github.giannigr.racmc.presentation.client.crank;

import com.github.giannigr.racmc.gameplay.crank.CrankSnapshot;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisCranks;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** One server run per attached level, with independent ordering for the two installations. */
final class CrankFrames {
    static final int TIMEOUT = 12;
    private final Map<ResourceLocation, Seen> frames = new HashMap<>();
    private UUID run;

    record Seen(CrankSnapshot frame, CrankSnapshot prior, long receipt, CrankAudioPlan audio,
                CrankAudioPlan.Cues cues, CrankPoseClock clock, CrankPoseClock.Sample pose,
                boolean knownOperator, boolean liveCompletion, boolean retiredOperator) {
        boolean controlsLocal() {
            return frame.phase().operating() && !retiredOperator;
        }

        float fraction(float partial, long now) {
            return now == receipt ? Math.clamp(partial, 0, 1) : 1;
        }

        double progress(float partial, long now) {
            return prior == null ? frame.progress() : Mth.lerp(fraction(partial, now), prior.progress(), frame.progress());
        }

        boolean sameOperator() {
            return prior != null && knownOperator;
        }

        Vec3 feet(float partial, long now) {
            return sameOperator() ? prior.feet().lerp(frame.feet(), fraction(partial, now)) : frame.feet();
        }

        float yaw(float partial, long now) {
            return sameOperator() ? Mth.rotLerp(fraction(partial, now), prior.yaw(), frame.yaw()) : frame.yaw();
        }

        double sink(double tick) {
            if (frame.phase() != CrankSnapshot.Phase.COMPLETE) return 0;
            return liveCompletion ? Math.clamp((tick - frame.phaseTick()) / 20, 0, 1) * .375 : .375;
        }
    }

    Seen accept(CrankSnapshot next, ResourceLocation dimension, long now) {
        if (!dimension.equals(next.level()) || NovalisCranks.PLACEMENTS.stream().noneMatch(p -> p.id().equals(next.placement()))
                || !valid(next) || run != null && !run.equals(next.run())) return null;
        var old = frames.get(next.placement());
        var previous = old == null ? null : old.frame();
        if (previous != null && (next.change() < previous.change() || next.tick() < previous.tick()
                || next.change() == previous.change() && next.tick() == previous.tick())) return null;
        run = next.run();
        boolean continuous = old != null && now >= old.receipt() && now - old.receipt() <= TIMEOUT;
        boolean changed = previous == null || next.change() != previous.change();
        var audio = continuous ? old.audio() : new CrankAudioPlan();
        var cues = changed || !continuous ? audio.accept(next.change(), next.progress(), next.progress() != next.previousProgress(),
                next.phase() == CrankSnapshot.Phase.COMPLETE) : CrankAudioPlan.QUIET;
        boolean sameLatch = previous != null && next.actor() != null && next.actor().equals(previous.actor())
                && next.latchTick() == previous.latchTick() && next.entityId() == previous.entityId();
        boolean sameActor = continuous && sameLatch;
        // A delayed heartbeat can update the world pose, but cannot revive an expired local latch.
        boolean retiredOperator = sameLatch && (!continuous || old.retiredOperator());
        var clock = sameActor ? old.clock() : new CrankPoseClock();
        float dt = sameActor ? (next.tick() - previous.tick()) / 20f : 0;
        var pose = clock.advance(next.phase() == CrankSnapshot.Phase.LATCH, (float) (next.speed() / (3.7 * .75)), dt);
        boolean liveCompletion = continuous && (cues.complete() || old.liveCompletion());
        var seen = new Seen(next, continuous && changed ? previous : null, now, audio, cues, clock, pose,
                sameActor, liveCompletion, retiredOperator);
        frames.put(next.placement(), seen);
        return seen;
    }

    Seen get(ResourceLocation placement) {
        return frames.get(placement);
    }

    void clear() {
        frames.clear();
        run = null;
    }

    static boolean valid(CrankSnapshot frame) {
        return frame.change() > 0 && frame.tick() >= frame.phaseTick() && frame.phaseTick() >= 0
                && frame.progress() >= 0 && frame.progress() <= 1
                && (frame.phase() != CrankSnapshot.Phase.COMPLETE || frame.progress() == 1)
                && frame.previousProgress() >= 0 && frame.previousProgress() <= 1
                && frame.phase().operating() == (frame.actor() != null && frame.entityId() >= 0)
                && frame.tick() >= frame.latchTick() && frame.latchTick() >= 0
                && Double.isFinite(frame.feet().lengthSqr()) && Float.isFinite(frame.yaw())
                && Double.isFinite(frame.orbitAngle()) && frame.speed() >= 0 && frame.speed() <= 3
                && Float.isFinite(frame.startViewYaw()) && Float.isFinite(frame.startViewPitch());
    }
}
