package com.github.giannigr.racmc.presentation.client.morph;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class MorphORayViewTest {
    public static void verifyRetailFit(Rac1AnimatedAsset art) {
        var idle = MorphORayView.idle(art);
        assertEquals(.149935, idle.emitter().x, 1e-5);
        assertEquals(-.039866, idle.emitter().y, 1e-5);
        assertEquals(.675677, idle.emitter().z, 1e-5);
        int[] indices = art.mesh().indices();
        for (int i = 0; i < indices.length; i += 3) {
            var a = point(idle, indices[i]).sub(idle.emitter());
            var b = point(idle, indices[i + 1]).sub(idle.emitter());
            var c = point(idle, indices[i + 2]).sub(idle.emitter());
            float cross = area(a, b, c);
            if (Math.abs(cross) < 1e-7) continue;
            var zero = new Vector3f();
            float u = area(zero, b, c) / cross, v = area(a, zero, c) / cross;
            float w = 1 - u - v;
            assertFalse(u >= 0 && v >= 0 && w >= 0 && a.z * u + b.z * v + c.z * w > 0,
                    "The indexed silhouette closes the emitter's forward aperture");
        }
        for (boolean left : new boolean[]{true, false}) {
            int sign = left ? -1 : 1;
            for (float aspect : new float[]{4f / 3, 16f / 9, 21f / 9}) {
                for (int fov : new int[]{60, 70, 90}) {
                    Matrix4f projection = projection(fov, aspect);
                    Matrix4f fit = MorphORayView.firstPerson(projection, left, idle);
                    assertNotNull(fit);
                    assertTrue(fit.determinant3x3() > 0, "No reflected held asset");
                    var lip = projection.transformProject(fit.transformPosition(new Vector3f(idle.emitter())));
                    assertEquals(sign * MorphORayView.SIDE, lip.x, 1e-5);
                    assertEquals(MorphORayView.HEIGHT, lip.y, 1e-5);
                    verifyRetailJoin(idle, fit, projection, aspect, sign);
                    var clip = new Matrix4f(projection).mul(fit);
                    float nearest = 1, widest = 0, low = 1, high = -1;
                    for (int index : indices) {
                        var vertex = clip.transformProject(point(idle, index));
                        assertTrue(sign * vertex.x >= .059f && vertex.isFinite(), "Mesh crosses the reticle");
                        if (point(idle, index).z < .55f) continue;
                        nearest = Math.min(nearest, sign * vertex.x);
                        widest = Math.max(widest, sign * vertex.x);
                        low = Math.min(low, vertex.y);
                        high = Math.max(high, vertex.y);
                    }
                    assertTrue(widest < .99 && low > -.99 && high < .8
                            && widest - nearest > .14 && high - low > .17,
                            "Readable front at " + left + "/" + aspect + "/" + fov + ": "
                                    + nearest + "," + widest + "," + low + "," + high);
                }
            }
        }
    }

    @Test void worldPalmUsesNativeSocketOnEachArmAndSkin() {
        for (int arm : new int[]{-1, 1}) {
            for (boolean slim : new boolean[]{false, true}) {
                for (float pitch : new float[]{-75, 0, 68}) {
                    float yaw = 132;
                    var socket = new Matrix4f().translation(arm * (slim ? .29f : .32f), 1.15f, .31f)
                            .rotateY(arm * .51f).rotateX(-1.83f).rotateZ(arm * .23f).scale(.9375f);
                    var palm = new Matrix4f(socket).rotate(MorphORayView.palmCorrection(socket, yaw, pitch))
                            .scale(MorphORayView.PALM_SCALE)
                            .translate(-MorphORayView.GRIP_X, -MorphORayView.GRIP_Y, -MorphORayView.GRIP_Z);
                    assertEquals(0, socket.getTranslation(new Vector3f()).distance(palm.transformPosition(
                            new Vector3f(MorphORayView.GRIP_X, MorphORayView.GRIP_Y, MorphORayView.GRIP_Z))), 1e-6);
                    var bore = palm.transformDirection(new Vector3f(0, 0, 1));
                    assertEquals(.62 * .9375, bore.length(), 1e-6);
                    assertEquals(1, Vec3.directionFromRotation(pitch, yaw).normalize()
                            .dot(MorphORayView.vec(bore.normalize())), 1e-6);
                    assertTrue(palm.transformDirection(new Vector3f(1, 0, 0)).y > 0);
                }
            }
        }
    }

    @Test void handLiftKeepsTheEmitterPixelAcrossWorldAndHandCameraFovs() {
        var camera = new Vec3(8, 52, -6);
        var forward = new Vec3(.28, -.24, -.93).normalize();
        var start = camera.add(forward.scale(.46)).add(.19, -.22, .03);
        var world = projection(103, 16f / 9).rotateZ(.071f).rotateX(-.27f).rotateY(.31f);
        for (int sign : new int[]{-1, 1}) {
            var hand = projection(70, 16f / 9);
            var at = new Vector3f(sign * .65f, -.40f, -1.6f);
            var lift = MorphORayView.lift(hand, new Matrix4f(world).invert(), at, camera, forward, start);
            assertNotNull(lift);
            var actual = world.transformProject(lift.subtract(camera).toVector3f());
            var expected = hand.transformProject(at);
            assertEquals(expected.x, actual.x, 1e-6);
            assertEquals(expected.y, actual.y, 1e-6);
        }
    }

    @Test void visualJoinStartsAtTheBoreWithoutMovingTheAcceptedEndpoint() {
        var start = new Vec3(.24, -.24, -.47);
        var end = new Vec3(.24, -.24, -6);
        var emitter = new MorphORayView.Emitter(start.add(-.08, .04, .03), new Vec3(0, 0, -1));
        var open = MorphORayView.chain(start, end, emitter, Vec3.ZERO, Vec3.ZERO, (a, b) -> true);
        assertEquals(emitter.position(), open[0]);
        assertEquals(end, open[open.length - 1]);
        assertEquals(start.lerp(end, .5), open[6]);
        var blocked = MorphORayView.chain(start, end, emitter, Vec3.ZERO, Vec3.ZERO,
                (a, b) -> !(a.equals(emitter.position()) && b.z < -.48));
        assertEquals(start, blocked[0]);
        assertEquals(end, blocked[blocked.length - 1]);
    }

    @Test void shortContactLeavesEitherBoreAndStillEndsAtServerContact() {
        for (int side : new int[]{-1, 1}) {
            var start = new Vec3(side * .24, -.24, -.47);
            var end = new Vec3(0, -.2, -.69);
            var emitter = new MorphORayView.Emitter(new Vec3(side * .16, -.20, -.44), new Vec3(0, 0, -1));
            var points = MorphORayView.chain(start, end, emitter, Vec3.ZERO, Vec3.ZERO, (a, b) -> true);
            assertEquals(emitter.position(), points[0]);
            assertEquals(end, points[points.length - 1]);
            assertTrue(points[1].subtract(points[0]).normalize().dot(emitter.bore()) > .98);
        }
    }

    private static void verifyRetailJoin(MorphORayView.Sample idle, Matrix4f fit, Matrix4f hand, float aspect, int sign) {
        var inverseWorld = projection(85, aspect).invert();
        var forward = new Vec3(0, 0, -1);
        var start = new Vec3(sign * .24, -.24, -.47);
        var tip = fit.transformPosition(new Vector3f(idle.emitter()));
        var ahead = fit.transformPosition(new Vector3f(idle.emitter()).add(0, 0, .18f));
        var emitter = MorphORayView.liftEmitter(hand, inverseWorld, tip, ahead, Vec3.ZERO, forward, start);
        assertNotNull(emitter);
        for (double distance : new double[]{.70, 2, 8}) {
            var contact = new Vec3(0, -.2, -distance);
            var points = MorphORayView.chain(start, contact, emitter, Vec3.ZERO, Vec3.ZERO, (from, to) -> true);
            assertEquals(emitter.position(), points[0]);
            assertEquals(contact, points[points.length - 1]);
            assertTrue(points[1].subtract(points[0]).normalize().dot(emitter.bore().normalize()) > .9);
        }
    }

    private static Matrix4f projection(int fov, float aspect) {
        return new Matrix4f().perspective((float) Math.toRadians(fov), aspect, .05f, 400);
    }

    private static Vector3f point(MorphORayView.Sample sample, int index) {
        int at = index * 3;
        var xyz = sample.vertices();
        return new Vector3f(xyz[at], xyz[at + 1], xyz[at + 2]);
    }

    private static float area(Vector3f a, Vector3f b, Vector3f c) {
        return (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x);
    }
}
