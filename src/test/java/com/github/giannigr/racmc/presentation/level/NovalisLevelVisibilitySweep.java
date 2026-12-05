package com.github.giannigr.racmc.presentation.level;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Alpha;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelVisibility;
import com.github.giannigr.racmc.presentation.level.NovalisLevelScene.Part;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Replays small camera steps on either verified disc without initializing GL. */
final class NovalisLevelVisibilitySweep {
    private static final Vec3 EAST = new Vec3(1, 0, 0);
    private static final Vec3 SOUTH = new Vec3(0, 0, 1);
    private static final double EYE_HEIGHT = 1.62;

    private NovalisLevelVisibilitySweep() {}

    static void report(NovalisLevelScene scene) {
        checkKnownSeam(scene);
        checkMissSeam(scene);
        checkNativeRange(scene);
        Vec3 landing = NovalisLevel.WORLD_ORIGIN;
        walk(scene, "landing-pad", landing, world(158.973312, 139.313293, 60), 8);
        walk(scene, "landing-berth", landing, world(165.030319, 130.393478, 61.14), 8);
        walk(scene, "landing-shallows", landing, world(174.88, 132.4, 59.55), 8);
        walk(scene, "waterworks", world(244.472, 125.022, 81.511), world(255.860, 143.616, 82.5), 8);
        walk(scene, "mushroom", world(109.813, 93.464, 57), world(112.73, 100.98, 56.9), 8);
        walk(scene, "crater-river", world(173.754, 174.734, 40.786), world(159.505, 208.443, 40), 8);
        walk(scene, "cave-crossings", new Vec3(2, 66, 14), new Vec3(2, 66, 30), 8);
        for (int chunks : new int[] {2, 8, 16}) {
            sweep(scene, "landing-turn-" + chunks, landing, landing, chunks, true);
        }
    }

    private static void checkKnownSeam(NovalisLevelScene scene) {
        Vec3 leftEye = world(163.999, 136.393478, 62.16);
        Vec3 rightEye = world(164.001, 136.393478, 62.16);
        var left = camera(scene, leftEye, EAST, 8);
        var right = camera(scene, rightEye, EAST, 8);
        assertEquals(2309, left.mask());
        assertEquals(2310, right.mask());
        int changedBit = 0;
        while (changedBit < Rac1LevelVisibility.ALWAYS_VISIBLE
                && !(scene.visibility().visible(left.mask(), changedBit)
                && !scene.visibility().visible(right.mask(), changedBit))) {
            changedBit++;
        }
        assertTrue(changedBit < Rac1LevelVisibility.ALWAYS_VISIBLE);
        var near = new Part(0, new AABB(leftEye, leftEye.add(.25, .25, .25)).move(3, 0, 0), changedBit, 0);
        var far = new Part(0, near.bounds().move(12, 0, 0), changedBit, 0);
        assertTrue(left.sees(near) && right.sees(near), "A subpixel eye step must not switch nearby seam coverage");
        assertTrue(left.sees(far));
        assertFalse(right.sees(far), "The distant part still follows the exact PVS");
    }

    private static void checkMissSeam(NovalisLevelScene scene) {
        Vec3 knownEye = new Vec3(2, 67.62, 18.795858);
        Vec3 missedEye = new Vec3(2, 67.62, 18.794358);
        var known = camera(scene, knownEye, SOUTH, 8);
        var missed = camera(scene, missedEye, SOUTH, 8);
        assertEquals(2220, known.mask());
        assertEquals(Rac1LevelVisibility.ALL_VISIBLE, missed.mask());
        int before = 0;
        int after = 0;
        int close = 0;
        for (var part : scene.parts()) {
            boolean knownSelected = known.sees(part);
            boolean oldMiss = legacyGates(missed, part) == 0;
            boolean newMiss = missed.sees(part);
            if (knownSelected != oldMiss) before++;
            if (knownSelected != newMiss) after++;
            if (oldMiss && part.bounds().distanceToSqr(missedEye) <= 64) {
                close++;
                assertTrue(newMiss, "Conservative near fallback at a bracketed miss");
            }
        }
        assertTrue(close > 0);
        assertTrue(after < before / 2, "A step into the known gap should not admit the whole exterior");
        var outsideEye = world(-64, 128, 62);
        var outside = camera(scene, outsideEye, EAST, 8);
        assertEquals(Rac1LevelVisibility.ALL_VISIBLE, outside.mask());
        var part = new Part(0, new AABB(outsideEye, outsideEye.add(.25, .25, .25)).move(16, 0, 0), 0, 0);
        assertTrue(outside.sees(part), "An unbracketed outside view must not inherit the cave mask");
        var waterworksEye = world(253.8638, 128.129501, 83.3);
        var waterworks = NovalisLevelView.from(waterworksEye, EAST, 8, scene.worldToSource(),
                scene.visibility(), box -> true);
        assertTrue(scene.parts().stream().limit(1004)
                .filter(p -> scene.visibility().visible(1992, p.visibilityBit())).noneMatch(waterworks::sees),
                "The upper Waterworks column must not select Gold Room fragments");
        System.out.printf("Cave gap subpixel step: decoder-only %d changed parts, guarded %d, %d close parts retained%n",
                before, after, close);
    }

    private static Vec3 world(double x, double y, double z) {
        return NovalisLevel.sourceToWorld(x, y, z);
    }

    private static void checkNativeRange(NovalisLevelScene scene) {
        var eye = NovalisLevel.WORLD_ORIGIN.add(0, EYE_HEIGHT, 0);
        var north = SOUTH.scale(-1);
        var shortView = camera(scene, eye, north, 8);
        var longView = camera(scene, eye, north, 16);
        for (int fragment : new int[] {166, 176, 223}) {
            Part part = scene.parts().get(fragment);
            assertEquals(2, legacyGates(shortView, part), "Only horizontal range excludes fragment " + fragment);
            assertFalse(shortView.sees(part));
            assertTrue(longView.sees(part));
        }
    }

    private static NovalisLevelView camera(NovalisLevelScene scene, Vec3 eye, Vec3 forward, int chunks) {
        var modelView = new Matrix4f().lookAlong(forward.toVector3f(), new Vector3f(0, 1, 0));
        var projection = new Matrix4f().perspective((float) Math.toRadians(70), 16f / 9, .05f, chunks * 64f);
        return NovalisLevelView.from(eye, chunks, scene.worldToSource(), scene.visibility(), modelView, projection);
    }

    private static void walk(NovalisLevelScene scene, String label, Vec3 start, Vec3 end, int chunks) {
        sweep(scene, label, start, end, chunks, false);
    }

    private static void sweep(NovalisLevelScene scene, String label, Vec3 start, Vec3 end, int chunks, boolean turn) {
        int steps = turn ? 360 : Math.max(2, (int) Math.ceil(start.distanceTo(end) / .0625));
        var direction = end.subtract(start).normalize();
        int count = scene.parts().size();
        int[] previousGates = new int[count];
        boolean[] selected = new boolean[count];
        long[] isolated = new long[16];
        long[] near = new long[16];
        long[] draws = new long[4];
        int[] peak = new int[4];
        int flips = 0;
        int rawFlips = 0;
        int misses = 0;
        long selectionNanos = 0;
        for (int step = 0; step <= steps; step++) {
            double t = (double) step / steps;
            Vec3 eye = start.lerp(end, t).add(0, EYE_HEIGHT, 0);
            Vec3 forward = turn ? Vec3.directionFromRotation(0, (float) (360 * t)) : direction;
            long startTime = System.nanoTime();
            var view = camera(scene, eye, forward, chunks);
            for (var part : scene.parts()) {
                int ordinal = part.ordinal();
                boolean visible = view.sees(part);
                if (step > 0 && visible != selected[ordinal]) flips++;
                selected[ordinal] = visible;
            }
            selectionNanos += System.nanoTime() - startTime;
            if (view.mask() == Rac1LevelVisibility.ALL_VISIBLE) misses++;
            for (var part : scene.parts()) {
                int gates = legacyGates(view, part);
                int last = previousGates[part.ordinal()];
                if (step > 0 && (last == 0) != (gates == 0)) {
                    rawFlips++;
                    int gate = last | gates;
                    isolated[gate]++;
                    if (part.bounds().distanceToSqr(eye) <= 144) near[gate]++;
                }
                previousGates[part.ordinal()] = gates;
            }
            int[] frame = submissions(scene, view, selected);
            for (int metric = 0; metric < frame.length; metric++) {
                draws[metric] += frame[metric];
                peak[metric] = Math.max(peak[metric], frame[metric]);
            }
        }
        System.out.printf(Locale.ROOT, "%s frames=%d missing=%d decoder-only flips=%d solo PVS/range/depth/frustum %s"
                        + " within 12 %s; final flips=%d sum [opaque pages, alpha ranges, faces, water layers]=%s"
                        + " peak=%s, CPU selection %.3f ms mean%n",
                label, steps + 1, misses, rawFlips, solo(isolated), solo(near), flips,
                Arrays.toString(draws), Arrays.toString(peak), selectionNanos / (steps + 1) / 1e6);
    }

    private static int[] submissions(NovalisLevelScene scene, NovalisLevelView view, boolean[] selected) {
        int[] frame = new int[4];
        for (var page : scene.pages()) {
            int spans = 0;
            for (var span : page.spans()) {
                if (span.dryFrame() == 0 && selected[span.part().ordinal()]) {
                    spans++;
                    frame[2] += span.count() / 3;
                }
            }
            if (page.material().alpha() == Alpha.BLEND) frame[1] += spans;
            else if (spans > 0) frame[0]++;
        }
        for (var surface : scene.waterSurfaces()) {
            if (view.sees(surface.part())) frame[3] += surface.layers().size();
        }
        return frame;
    }

    private static int legacyGates(NovalisLevelView view, Part part) {
        var box = part.bounds();
        double dx = Math.max(0, Math.max(box.minX - view.eye().x, view.eye().x - box.maxX));
        double dz = Math.max(0, Math.max(box.minZ - view.eye().z, view.eye().z - box.maxZ));
        var forward = view.forward();
        double radius = (Math.abs(forward.x) * box.getXsize() + Math.abs(forward.y) * box.getYsize()
                + Math.abs(forward.z) * box.getZsize()) * .5;
        int gates = 0;
        if (!view.visibility().visible(view.mask(), part.visibilityBit())) gates |= 1;
        if (dx * dx + dz * dz > view.distance() * view.distance()) gates |= 2;
        if (part.drawDistance() > 0 && view.depth(box) - radius > part.drawDistance()) gates |= 4;
        if (!view.frustum().test(box)) gates |= 8;
        return gates;
    }

    private static String solo(long[] counts) {
        return Arrays.toString(new long[] {counts[1], counts[2], counts[4], counts[8]});
    }
}
