package com.github.giannigr.racmc.presentation.client.race;

import com.github.giannigr.racmc.gameplay.race.RaceScene;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;
import net.minecraft.util.Mth;

/** Advances once per client tick so packet arrival can't change a partially rendered interval. */
final class RivalPlayback {
    private static final int MAX_SAMPLE_SPAN = 4;
    private static final int HISTORY_TICKS = 8;
    private static final int TIMEOUT_TICKS = 20;
    private static final float NEW_YAW_WEIGHT = .65f;

    record Frame(long gameTick, int elapsedTicks, RaceScene.Racer[] rivals) {}

    record Sample(Frame from, Frame to, float fraction) {
        float elapsedTicks() {
            return Mth.lerp(fraction, from.elapsedTicks(), to.elapsedTicks());
        }

        private RaceScene.Racer pose(int slot) {
            var before = from.rivals()[slot];
            var after = to.rivals()[slot];
            if (before == null) return after;
            if (after == null || from == to || fraction == 0) return before;
            if (fraction == 1) return after;
            return new RaceScene.Racer(slot, 0, before.feet().lerp(after.feet(), fraction),
                    Mth.rotLerp(fraction, before.yaw(), after.yaw()));
        }
    }

    private final ArrayDeque<Frame> queued = new ArrayDeque<>();
    private final Frame[] firstVisible = new Frame[RaceScene.GRID_SIZE];
    private RaceScene latest;
    private List<Frame> playing = List.of();
    private long sequence;
    private int age;
    private long start;
    private double startFraction;
    private double advance;
    private float renderedPartial;

    void accept(RaceScene frame) {
        if (frame.sequence() <= sequence) return;
        sequence = frame.sequence();
        if (frame.racers().isEmpty()) {
            clear();
            return;
        }
        if (latest != null && !latest.raceId().equals(frame.raceId())) {
            clear();
        } else if (latest != null && frame.gameTick() <= latest.gameTick()) {
            return;
        }
        age = 0;
        var poses = new RaceScene.Racer[RaceScene.GRID_SIZE];
        for (var racer : frame.racers()) {
            if (racer.rival()) poses[racer.slot()] = racer;
        }
        if (latest != null && frame.gameTick() - latest.gameTick() == 1) {
            // Spread abrupt tangent changes over adjacent samples. Use the raw
            // prior yaw so a turn has no accumulating lag, and leave the rail alone.
            for (var previous : latest.racers()) {
                var current = poses[previous.slot()];
                if (!previous.rival() || current == null) continue;
                poses[previous.slot()] = new RaceScene.Racer(current.slot(), 0, current.feet(),
                        Mth.rotLerp(NEW_YAW_WEIGHT, previous.yaw(), current.yaw()));
            }
        }
        var visual = new Frame(frame.gameTick(), frame.elapsedTicks(), poses);
        // A missing slot becomes invisible immediately, including at the finish.
        // A slot that reappears must never use samples from the old visibility interval.
        for (int slot = 0; slot < firstVisible.length; slot++) {
            if (poses[slot] == null) firstVisible[slot] = null;
            else if (firstVisible[slot] == null) firstVisible[slot] = visual;
        }
        if (latest == null) {
            start = frame.gameTick();
            playing = List.of(visual);
        } else if (frame.gameTick() - latest.gameTick() > MAX_SAMPLE_SPAN) {
            // A long omission has no defensible path between its endpoints.
            queued.clear();
        }
        latest = frame;
        queued.addLast(visual);
        while (latest.gameTick() - queued.getFirst().gameTick() > HISTORY_TICKS) queued.removeFirst();
    }

    void tick() {
        if (latest == null) return;
        if (++age > TIMEOUT_TICKS) {
            clear();
            return;
        }
        // Carry the previous frame endpoint into this interval. All render frames
        // in a tick see the same server-time range, even if a packet arrives mid-tick.
        double end = startFraction + advance;
        start += (long) end;
        startFraction = end % 1;
        if (start < queued.getFirst().gameTick()) {
            start = queued.getFirst().gameTick();
            startFraction = 0;
        }
        // The published interval is the playback buffer: interpolate only up to the
        // newest sample already received at Post, never into an unreceived tick.
        double available = latest.gameTick() - start - startFraction;
        double rate = available > 1 ? 1.25 : 1;
        advance = Math.clamp(available, 0, rate);
        playing = List.copyOf(queued);
        renderedPartial = 0;
    }

    Sample sample(float partial) {
        if (playing.isEmpty()) return null;
        renderedPartial = Math.max(renderedPartial, Mth.clamp(partial, 0, 1));
        double time = startFraction + advance * renderedPartial;
        Frame from = playing.getFirst();
        for (Frame to : playing) {
            long relative = to.gameTick() - start;
            if (relative >= time) {
                long gap = to.gameTick() - from.gameTick();
                return new Sample(from, to, gap == 0 ? 0 : (float) (1 - (relative - time) / gap));
            }
            from = to;
        }
        return new Sample(from, from, 0);
    }

    boolean hasRivals() {
        for (var first : firstVisible) if (first != null) return true;
        return false;
    }

    RaceScene.Racer pose(Sample sample, int slot) {
        var first = firstVisible[slot];
        if (first == null) return null;
        if (sample.from().gameTick() < first.gameTick()) return first.rivals()[slot];
        return sample.pose(slot);
    }

    void reset() {
        clear();
        sequence = 0;
    }

    private void clear() {
        queued.clear();
        latest = null;
        playing = List.of();
        Arrays.fill(firstVisible, null);
        age = 0;
        startFraction = advance = 0;
        renderedPartial = 0;
    }
}
