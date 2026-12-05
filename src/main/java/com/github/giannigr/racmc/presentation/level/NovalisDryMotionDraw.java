package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.DryMotion;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import net.minecraft.world.phys.Vec3;

/** Selects one baked retail pose per draw part. All state belongs to this client scene. */
final class NovalisDryMotionDraw {
    record Binding(Vec3 pivot, boolean reactive, List<Float> times, double duration) {
        static Binding from(Vec3 pivot, DryMotion motion) {
            return new Binding(pivot, motion.reactsToRunning(),
                    motion.poses().stream().map(pose -> pose.seconds()).toList(), motion.duration());
        }

        int frame(double seconds) {
            int pose = 0;
            while (pose + 1 < times.size() && times.get(pose + 1) <= seconds) pose++;
            return pose + 1;
        }
    }

    private final Map<Integer, Binding> bindings;
    private final double[] started;
    private final int[] frames;
    private final double radiusSquared;
    private final double travelSquared;
    private Object actor;
    private double sceneStarted = Double.NaN;
    private double lastSample = Double.NEGATIVE_INFINITY;

    NovalisDryMotionDraw(int parts, Map<Integer, Binding> bindings, double blocksPerUnit) {
        this.bindings = bindings;
        this.started = new double[bindings.isEmpty() ? 0 : parts];
        this.frames = new int[started.length];
        Arrays.fill(started, Double.NaN);
        radiusSquared = blocksPerUnit * blocksPerUnit; // Retail GrassUpdate: within one source unit.
        double travel = 2 * blocksPerUnit / 20;
        travelSquared = travel * travel; // More than two source units per second at Minecraft's tick rate.
    }

    void sample(double tick, Object player, Vec3 point, double displacementSquared) {
        if (bindings.isEmpty()) return;
        if (player != actor || tick < lastSample) {
            actor = player;
            Arrays.fill(started, Double.NaN);
        }
        if (!Double.isFinite(sceneStarted) || tick < lastSample) sceneStarted = tick;
        lastSample = tick;
        double seconds = (tick - sceneStarted) / 20;
        for (var entry : bindings.entrySet()) {
            int part = entry.getKey();
            var motion = entry.getValue();
            if (!motion.reactive()) {
                frames[part] = motion.frame(seconds % motion.duration());
                continue;
            }
            if (Double.isFinite(started[part]) && seconds - started[part] >= motion.duration()) {
                started[part] = Double.NaN;
            }
            if (!Double.isFinite(started[part]) && point != null && displacementSquared > travelSquared
                    && point.distanceToSqr(motion.pivot()) < radiusSquared) {
                started[part] = seconds;
            }
            frames[part] = Double.isFinite(started[part]) ? motion.frame(seconds - started[part]) : 0;
        }
    }

    boolean selects(NovalisLevelScene.Span span) {
        return frames.length == 0 ? span.dryFrame() == 0 : frames[span.part().ordinal()] == span.dryFrame();
    }
}
