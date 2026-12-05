package com.github.giannigr.racmc.presentation.client.mine;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.mine.MineGloveArt;
import com.github.giannigr.racmc.presentation.client.glove.GloveCuffContactEvidence;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public final class MineGloveProjectionTest {
    private static final int WIDTH = 224;
    private static final int HEIGHT = 128;
    private static final float[] FOV = {60, 70, 90};
    private static final float[] ASPECT = {4f / 3, 16f / 9, 21f / 9};
    private static final float[][] MOTIONS = {{0, 0, 0}, {.55f, 0, 0}, {0, .30f, 0}, {0, 1, 0}, {0, 0, .35f}};

    public static void verify(MineGloveArt.Media media) {
        var sample = MineGloveItemDrawing.sample(media);
        var grip = sample.grip().origin();
        assertEquals(.018774, grip.x, .000003);
        assertEquals(-.048335, grip.y, .000003);
        assertEquals(.248438, grip.z, .000003);
        var art = media.glove();
        var rig = Rac1AnimationEvaluator.evaluateChain(art.skeleton(), art.animations()[1], 0);
        assertEquals(0, rig[14], .00001f);
        assertTrue(rig[2 * 16 + 14] > .16f, "Retail palm is distal to its cuff");
        for (int finger : new int[]{5, 8, 11, 14}) {
            assertTrue(rig[finger * 16 + 14] > .37f && rig[finger * 16 + 13] < -.10f,
                    "Retail fingertips extend on +Z and curl toward -Y");
        }
        var landmark = sample.grip().mineRotation().transform(new Vector3f(1, 0, 0));
        assertEquals(1, landmark.x, .000001);
        double smallest = 1, largest = 0;
        for (boolean left : new boolean[]{true, false}) {
            int side = left ? -1 : 1;
            for (float fov : FOV) for (float aspect : ASPECT) for (float[] motion : MOTIONS) {
                var projection = new Matrix4f().perspective((float) Math.toRadians(fov), aspect, .05f, 100);
                var hand = MineGloveView.hand(projection, left, motion[0], motion[1], motion[2], sample.vertices(), grip);
                assertNotNull(hand);
                var forward = hand.transformDirection(new Vector3f(0, 0, 1));
                assertTrue(side * forward.x < -.45f && forward.z < -.48f);
                assertTrue(hand.transformDirection(new Vector3f(0, 1, 0)).z > .22f,
                        "The nail side must face the player instead of disappearing edge-on");
                var socket = hand.transformPosition(new Vector3f(grip));
                var center = projection.transformProject(new Vector3f(socket));
                assertTrue(side * center.x > .25f && center.y < -.15f && center.y > -.8f);
                var matrix = new Matrix4f(projection).mul(hand);
                var points = new Vector3f[sample.vertices().length / 3];
                for (int i = 0; i < points.length; i++) {
                    var source = new Vector3f(sample.vertices()[i * 3], sample.vertices()[i * 3 + 1],
                            sample.vertices()[i * 3 + 2]);
                    assertTrue(hand.transformPosition(new Vector3f(source)).z < -.10f);
                    points[i] = matrix.transformProject(source);
                    assertTrue(side * points[i].x >= .1349f, "Projected shell reached the reticle");
                }
                double coverage = coverage(points, art.mesh().indices());
                assertTrue(coverage > .018 && coverage < .34, "Unreadable hand silhouette: " + coverage);
                if (fov == 70 && aspect == 16f / 9 && motion == MOTIONS[0]) {
                    assertEquals(.11155, coverage, .006, "The corrected idle glove should match the accepted apparent size");
                }
                smallest = Math.min(smallest, coverage);
                largest = Math.max(largest, coverage);
            }
        }
        verifyPalm(sample.grip(), sample.vertices(), art.mesh().indices());
        System.out.printf("Mine Glove indexed silhouette across both hands/FOV/aspects/motion: %.2f–%.2f%%%n",
                smallest * 100, largest * 100);
    }

    private static void verifyPalm(MineGloveView.Grip grip, float[] vertices, int[] indices) {
        for (boolean left : new boolean[]{true, false}) for (boolean slim : new boolean[]{true, false}) {
            int side = left ? -1 : 1;
            // Same arm and item-layer axes as the renderer, with no inherited model scale.
            var layer = new Matrix4f().translation(slim ? side / 32f : 0, 0, 0)
                    .rotateX((float) (-Math.PI / 2)).rotateY((float) Math.PI)
                    .translate(side / 16f, .125f, -.625f);
            var mounted = layer.mul(MineGloveView.palm(left, slim));
            var tip = mounted.transformPosition(new Vector3f(.017f, .019f, .45288f));
            var cuff = mounted.transformPosition(new Vector3f(.017f, .019f, 0));
            assertEquals(-side * (slim ? .03125 : .0625), cuff.x, .00001);
            assertEquals(slim ? .3125 : .25, cuff.y, .00001);
            assertEquals(0, cuff.z, .00001);
            assertTrue(tip.y > .68f && tip.y < .75f, "Wearable fit does not cover the native palm");
            assertTrue(mounted.transformDirection(new Vector3f(0, 1, 0)).z > 1,
                    "The authored back of the hand must face the dorsal side");
            assertTrue(side * mounted.transformDirection(new Vector3f(1, 0, 0)).x < 0,
                    "Thumb must face inward on either hand");
            var carry = new Matrix4f(mounted).mul(MineGloveView.loadedMine(grip, slim));
            assertTrue(carry.getTranslation(new Vector3f()).distance(
                    mounted.transformPosition(new Vector3f(grip.origin()))) < .00001f,
                    "Rendered mine and throw handoff share the rotated palm");
            float oldScale = slim ? .63f : .75f;
            var oldProp = new Matrix4f().scale(oldScale, 1.18f, oldScale).rotate(grip.mineRotation()).scale(.5f);
            for (var axis : new Vector3f[]{new Vector3f(1, 0, 0), new Vector3f(0, 1, 0), new Vector3f(0, 0, 1)}) {
                assertEquals(oldProp.transformDirection(new Vector3f(axis)).length(),
                        carry.transformDirection(axis).length(), .00001f, "Held mine keeps its own dimensions");
            }
            assertTrue(vertices.length > 2000);
            GloveCuffContactEvidence.verify(vertices, indices, MineGloveView.palm(left, slim),
                    MineGloveItemDrawing.cuffProfile(slim), left, slim, "Mine Glove");
        }
    }

    private static double coverage(Vector3f[] points, int[] indices) {
        var pixels = new boolean[WIDTH * HEIGHT];
        for (int i = 0; i < indices.length; i += 3) {
            var a = points[indices[i]];
            var b = points[indices[i + 1]];
            var c = points[indices[i + 2]];
            int x0 = Math.max(0, pixel(Math.min(a.x, Math.min(b.x, c.x)), WIDTH));
            int x1 = Math.min(WIDTH - 1, pixel(Math.max(a.x, Math.max(b.x, c.x)), WIDTH));
            int y0 = Math.max(0, pixel(Math.min(a.y, Math.min(b.y, c.y)), HEIGHT));
            int y1 = Math.min(HEIGHT - 1, pixel(Math.max(a.y, Math.max(b.y, c.y)), HEIGHT));
            for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
                float nx = (x + .5f) * 2 / WIDTH - 1;
                float ny = (y + .5f) * 2 / HEIGHT - 1;
                float ab = side(a, b, nx, ny), bc = side(b, c, nx, ny), ca = side(c, a, nx, ny);
                if (ab >= 0 && bc >= 0 && ca >= 0 || ab <= 0 && bc <= 0 && ca <= 0) pixels[x + y * WIDTH] = true;
            }
        }
        int visible = 0;
        for (boolean filled : pixels) if (filled) visible++;
        return (double) visible / pixels.length;
    }

    private static int pixel(float ndc, int size) { return (int) Math.floor((ndc + 1) * size / 2); }

    private static float side(Vector3f a, Vector3f b, float x, float y) {
        return (b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x);
    }

    @Test void projectionLiftMatchesScreenAndLimitsHiddenOrObstructedCandidates() {
        var hand = new Matrix4f().perspective(1.1f, 16f / 9, .05f, 100);
        var world = new Matrix4f().perspective(1.4f, 16f / 9, .05f, 100);
        var eye = new Vec3(3, 2, 1);
        var forward = new Vec3(0, 0, -1);
        var accepted = eye.add(0, 0, -.7);
        var handPoint = new Vector3f(.22f, -.31f, -.8f);
        var lifted = MineGloveView.lift(hand, new Matrix4f(world).invert(), handPoint, eye, forward, accepted);
        assertNotNull(lifted);
        var expected = hand.transformProject(new Vector3f(handPoint));
        var delta = lifted.subtract(eye);
        var actual = world.transformProject(new Vector3f((float) delta.x, (float) delta.y, (float) delta.z));
        assertEquals(expected.x, actual.x, .00001);
        assertEquals(expected.y, actual.y, .00001);
        assertEquals(.7, -delta.z, .00001);
        assertNull(MineGloveView.lift(hand, new Matrix4f(world).invert(), new Vector3f(.2f, 0, .1f),
                eye, forward, accepted));
        assertNull(MineGloveView.lift(hand, new Matrix4f(world).invert(), handPoint, eye, forward, eye.add(0, 0, -3)));
    }

    @Test void correctedFlightJoinsThePoseAndFallsBackForEitherObstructedSegment() {
        var eye = new Vec3(0, 1.6, 0);
        var source = new Vec3(.25, 1.1, .6);
        var visible = source.add(.18, -.14, 0);
        var tracked = source.add(0, -.2, .5);
        var join = visible.subtract(source);
        assertEquals(join, MineGloveView.join(source, visible, tracked, eye, 0, (a, b) -> true));
        assertEquals(join.scale(.5), MineGloveView.join(source, visible, tracked, eye, 2, (a, b) -> true));
        assertEquals(Vec3.ZERO, MineGloveView.join(source, visible, tracked, eye, 4, (a, b) -> true));
        assertEquals(Vec3.ZERO, MineGloveView.join(source, null, tracked, eye, 0, (a, b) -> true));
        assertEquals(Vec3.ZERO, MineGloveView.join(source, visible, tracked, eye, 0, (a, b) -> a == eye));
        assertEquals(Vec3.ZERO, MineGloveView.join(source, visible, tracked, eye, 0, (a, b) -> a == tracked));
    }
}
