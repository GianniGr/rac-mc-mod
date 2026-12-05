package com.github.giannigr.racmc.levels.rac1.rilgar.buttons;

import com.github.giannigr.racmc.games.rac1.asset.level.RilgarButtonGeometry.Pair;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarButtonGeometry.Surface;
import java.util.ArrayList;
import java.util.List;

/** One clock for both leaves. A rejected proposal consumes no source steps. */
public final class RilgarFlapActuation {
    private static final float DT = 1f / 60f;
    private static final float RATE = 12.566371f;
    private static final float ACCELERATION = (DT * DT) * RATE;
    private static final float MAX_VELOCITY = DT * RATE;
    private static final float OPEN_ANGLE = Float.intBitsToFloat(0x3f32b8c2);

    public record Pose(float angle, Surface mirrored, Surface plain) {}
    public record Arc(Pose from, Pose to) {}
    public record Plan(int predecessor, List<Arc> arcs) {
        public Plan {
            arcs = List.copyOf(arcs);
        }

        public Pose target() { return arcs.getLast().to(); }
        public int targetStep() { return predecessor + arcs.size(); }
    }

    private record Phase(float angle, float velocity) {
        Phase next() {
            float delta = OPEN_ANGLE - angle;
            float speed;
            if (velocity * delta < 0 || delta == 0) {
                speed = approach(velocity, 0, ACCELERATION);
            } else {
                float stop = velocity * velocity / ACCELERATION * .5f;
                if (Math.abs(delta) < stop) {
                    float brake = stop < Math.abs(delta) + Math.abs(velocity) ? ACCELERATION : ACCELERATION * 1.1f;
                    speed = approach(velocity, 0, brake);
                } else {
                    float cap = Math.min(MAX_VELOCITY, (float) Math.sqrt(Math.abs(2 * ACCELERATION * delta)));
                    speed = approach(velocity, Math.copySign(cap, delta), ACCELERATION);
                }
                if (Math.abs(delta) <= Math.abs(speed)) return new Phase(OPEN_ANGLE, speed);
            }
            return new Phase(angle + speed, speed);
        }

        private static float approach(float value, float target, float step) {
            return value + Math.clamp(target - value, -step, step);
        }
    }

    private static final List<Float> ANGLES = angles();
    private final Pair pair;
    private int acceptedStep;
    private Pose accepted;

    public RilgarFlapActuation(Pair pair) {
        this.pair = pair;
        accepted = sample(0);
    }

    public Pose accepted() { return accepted; }

    public int acceptedStep() { return acceptedStep; }

    static boolean validStep(int step) {
        return step >= 0 && step < ANGLES.size() && (step % 3 == 0 || step == ANGLES.size() - 1);
    }

    void resume(int step) {
        if (!validStep(step)) throw new IllegalArgumentException("Invalid saved flap step");
        accepted = sample(step);
        acceptedStep = step;
    }

    public Plan propose() {
        var arcs = new ArrayList<Arc>(3);
        var pose = accepted;
        for (int step = acceptedStep + 1; step <= Math.min(acceptedStep + 3, ANGLES.size() - 1); step++) {
            var next = sample(step);
            arcs.add(new Arc(pose, next));
            pose = next;
        }
        return new Plan(acceptedStep, arcs);
    }

    /** Commit only the checked plan for the current predecessor, on the owning thread. */
    void accept(Plan plan) {
        if (plan.predecessor != acceptedStep || plan.arcs.isEmpty()) throw new IllegalStateException("Stale flap proposal");
        accepted = plan.target();
        acceptedStep = plan.targetStep();
    }

    Pose sample(int step) {
        float angle = ANGLES.get(step);
        return new Pose(angle, pair.mirrored().at(-angle), pair.plain().at(angle));
    }

    private static List<Float> angles() {
        var result = new ArrayList<Float>();
        var phase = new Phase((float) (Math.PI / 2), 0);
        result.add(phase.angle);
        for (int i = 0; i < 120; i++) {
            var next = phase.next();
            if (next.equals(phase)) break;
            result.add(next.angle);
            phase = next;
        }
        if (phase.angle != OPEN_ANGLE || phase.velocity != 0) throw new IllegalStateException("Flap did not settle");
        return List.copyOf(result);
    }
}
