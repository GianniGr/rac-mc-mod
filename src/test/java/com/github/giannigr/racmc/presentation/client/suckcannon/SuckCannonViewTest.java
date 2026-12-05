package com.github.giannigr.racmc.presentation.client.suckcannon;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.presentation.client.Rac1ImportedItemPose;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class SuckCannonViewTest {
    static final double[] ASPECTS = {4.0 / 3, 16.0 / 9, 21.0 / 9};

    public static void retail(Rac1AnimatedAsset held, Rac1AnimatedAsset ratchet, int stance) {
        var idle = SuckCannonPose.sample(held, 1, 0);
        var bounds = Rac1ImportedItemPose.bounds(idle.vertices());
        assertEquals(bounds[5], idle.mouth().z, .00003);
        assertTrue(idle.bore().z > .99999, "Source mouth attachment first basis is forward");
        var source = java.util.Arrays.stream(ratchet.animations())
                .filter(clip -> clip.name().equals("ratchet_sequence_" + stance)).findFirst().orElseThrow();
        int[] hand = ratchet.attachmentChain(0);
        assertEquals(56, hand[hand.length - 1]);
        var sourcePalm = new Matrix4f().set(Rac1AnimationEvaluator.evaluateChain(ratchet.skeleton(), source, 0), 56 * 16);
        var originalUp = sourcePalm.transformDirection(new Vector3f(1, 0, 0)).normalize();
        var originalBore = sourcePalm.transformDirection(new Vector3f(idle.bore())).normalize();
        assertTrue(originalUp.y > .85, "Source +X is upright");
        assertTrue(originalBore.x > .85, "Grip bore follows Ratchet forward");

        double smallest = 1, largest = 0;
        var poses = new SuckCannonPose.Sample[]{
                idle, SuckCannonPose.sample(held, 0, .30f), SuckCannonPose.sample(held, 0, .9f),
                SuckCannonPose.sample(held, 3, .35f), SuckCannonPose.sample(held, 4, .18f),
                SuckCannonPose.sample(held, 5, .2f), SuckCannonPose.sample(held, 6, 0)
        };
        for (int fov : new int[]{60, 70, 90}) {
            for (double aspect : ASPECTS) {
                var projection = new Matrix4f().perspective((float) Math.toRadians(fov), (float) aspect, .05f, 100);
                for (boolean left : new boolean[]{true, false}) {
                    var fit = SuckCannonPose.firstPerson(projection, left, idle);
                    var ndc = new Matrix4f(projection).mul(fit).transformProject(new Vector3f(idle.mouth()));
                    assertEquals(left ? -.48 : .48, ndc.x, 1e-5);
                    assertEquals(-.43, ndc.y, 1e-5);
                    double coverage = coverage(new Matrix4f(projection).mul(fit), idle.vertices(), held.mesh().indices());
                    assertTrue(coverage > .04 && coverage < .34, "Readable neutral silhouette, viewport " + coverage);
                    smallest = Math.min(smallest, coverage);
                    largest = Math.max(largest, coverage);
                    var bobbed = new Matrix4f().translate(left ? .025f : -.025f, .025f, 0).rotateX(.04f).rotateY(.045f).mul(fit);
                    var worldProjection = new Matrix4f().perspective((float) Math.toRadians(fov + 8),
                            (float) aspect, .05f, 180);
                    var rendered = fit.transformPosition(new Vector3f(idle.mouth()));
                    var from = new Vec3(left ? -.27 : .27, -.30, -.74);
                    var socket = SuckCannonView.lift(projection, new Matrix4f(worldProjection).invert(),
                            rendered, Vec3.ZERO, new Vec3(0, 0, -1), from);
                    assertNotNull(socket);
                    var end = from.add(0, 0, -15);
                    assertEquals(socket, SuckCannonEffects.joined(from, end, socket, 0, (a, b) -> true));
                    for (var moving : poses) coverage(new Matrix4f(projection).mul(bobbed), moving.vertices(), held.mesh().indices());
                }
            }
        }
        for (int side : new int[]{-1, 1}) {
            for (boolean slim : new boolean[]{true, false}) {
                for (float pitch : new float[]{-60, -25, 0, 35, 60}) {
                    var palm = mockPalm(slim, side, pitch);
                    var placed = new Matrix4f(palm).mul(SuckCannonPose.palm(palm, 37, pitch));
                    assertEquals(palm.getTranslation(new Vector3f()), placed.getTranslation(new Vector3f()));
                    var aim = new Vector3f(0, 0, 1).rotateX((float) Math.toRadians(pitch))
                            .rotateY((float) Math.toRadians(-37));
                    var bore = placed.transformDirection(new Vector3f(idle.bore()));
                    assertTrue(bore.normalize().dot(aim) > .9999);
                    assertTrue(placed.transformDirection(new Vector3f(1, 0, 0)).normalize().y >= .49);
                    assertEquals(.643, (bounds[5] - bounds[2]) * placed.transformDirection(new Vector3f(idle.bore())).length(),
                            .002);
                }
            }
        }
        System.out.printf("P80 hand neutral occupancy %.2f–%.2f%% over 18 projections%n", smallest * 100, largest * 100);
    }

    private static Matrix4f mockPalm(boolean slim, int side, float pitch) {
        return new Matrix4f().rotateY((float) Math.toRadians(143)).scale(-.9375f, -.9375f, .9375f)
                .translate(0, -1.501f, 0).translate(-side * (slim ? 4.5f : 5) / 16, (slim ? 2.5f : 2) / 16, 0)
                .rotateY(-side * .30f).rotateX((float) Math.toRadians(-90 + pitch) + .1f)
                .rotateX(-(float) Math.PI / 2).rotateY((float) Math.PI).translate(side / 16f, .125f, -.625f);
    }

    private static double coverage(Matrix4f screen, float[] vertices, int[] indices) {
        var points = new Vector3f[vertices.length / 3];
        for (int i = 0; i < points.length; i++) {
            var vector = new Vector3f(vertices[3 * i], vertices[3 * i + 1], vertices[3 * i + 2]);
            points[i] = screen.transformProject(vector);
        }
        int size = 60;
        boolean[] covered = new boolean[size * size];
        for (int i = 0; i < indices.length; i += 3) {
            var a = points[indices[i]];
            var b = points[indices[i + 1]];
            var c = points[indices[i + 2]];
            assertFalse(inside(a, b, c, 0, 0), "Triangle crosses the reticle");
            int x0 = Math.max(0, (int) Math.floor((Math.min(a.x, Math.min(b.x, c.x)) + 1) * size / 2));
            int y0 = Math.max(0, (int) Math.floor((Math.min(a.y, Math.min(b.y, c.y)) + 1) * size / 2));
            int x1 = Math.min(size - 1, (int) Math.ceil((Math.max(a.x, Math.max(b.x, c.x)) + 1) * size / 2));
            int y1 = Math.min(size - 1, (int) Math.ceil((Math.max(a.y, Math.max(b.y, c.y)) + 1) * size / 2));
            for (int y = y0; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) {
                    if (inside(a, b, c, 2f * (x + .5f) / size - 1, 2f * (y + .5f) / size - 1)) covered[y * size + x] = true;
                }
            }
        }
        int count = 0;
        for (var pixel : covered) if (pixel) count++;
        return count / (double) covered.length;
    }

    private static boolean inside(Vector3f a, Vector3f b, Vector3f c, float x, float y) {
        float ab = edge(a, b, x, y), bc = edge(b, c, x, y), ca = edge(c, a, x, y);
        return ab > 0 && bc > 0 && ca > 0 || ab < 0 && bc < 0 && ca < 0;
    }

    private static float edge(Vector3f a, Vector3f b, float x, float y) {
        return (x - a.x) * (b.y - a.y) - (y - a.y) * (b.x - a.x);
    }

    @Test void joinStartsAtVisibleMouthButKeepsAcceptedEndpointEvenOnShortSpans() {
        var start = new Vec3(.22, 1.4, .7);
        var mouth = start.add(.3, -.12, -.3);
        var end = start.add(0, 0, .3);
        assertEquals(mouth, SuckCannonEffects.joined(start, end, mouth, 0, (a, b) -> true));
        assertEquals(end, SuckCannonEffects.joined(start, end, mouth, 1, (a, b) -> true));
        assertEquals(start, SuckCannonEffects.joined(start, end, mouth, 0, (a, b) -> false));
    }
}
