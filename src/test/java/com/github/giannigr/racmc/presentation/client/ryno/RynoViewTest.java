package com.github.giannigr.racmc.presentation.client.ryno;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.gameplay.weapons.ryno.RynoAim;
import com.github.giannigr.racmc.gameplay.weapons.ryno.RynoBallistics;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class RynoViewTest {
    public static void retail(Rac1AnimatedAsset art) {
        var idle = RynoView.sample(art, 1, 0);
        var keys = art.animations()[0].sourceTiming().sourceSeconds();
        var poses = new ArrayList<RynoView.Pose>(keys.length + 1);
        var drawKeys = new float[keys.length][];
        for (int i = 0; i < keys.length; i++) {
            var pose = RynoView.sample(art, 0, keys[i]);
            drawKeys[i] = pose.vertices();
            poses.add(pose);
        }
        poses.add(idle);
        float min = 1, max = 0;
        for (int fov : new int[]{60, 70, 90}) {
            for (float aspect : new float[]{4f / 3, 16f / 9, 21f / 9}) {
                var projection = projection(fov, aspect);
                for (boolean left : new boolean[]{true, false}) {
                    var fit = RynoView.firstPerson(projection, left, idle, drawKeys);
                    assertNotNull(fit);
                    var ndc = new Matrix4f(projection).mul(fit);
                    var center = ndc.transformProject(new Vector3f(idle.sockets()[4]));
                    assertEquals(left ? -RynoView.SCREEN_X : RynoView.SCREEN_X, center.x, 1e-5);
                    assertEquals(RynoView.SCREEN_Y, center.y, 1e-5);
                    for (var pose : poses) {
                        assertClearReticle(ndc, fit, pose);
                    }
                    float area = coverage(ndc, idle.vertices(), art.mesh().indices());
                    assertTrue(area > .025f && area < .24f, "Readable launcher viewport fraction: " + area);
                    min = Math.min(min, area);
                    max = Math.max(max, area);
                    joinsHandProjection(projection, projection(fov + 5, aspect), fit, idle, left);
                }
            }
        }
        System.out.printf("R.Y.N.O. first-person viewport coverage %.2f to %.2f%%%n", 100 * min, 100 * max);
        verifyWorldPalms(idle);
    }

    @Test void launchJoinStartsAtTheTailAndFallsBackForBlockedOrOldSamples() {
        var launch = new Vec3(.22, 1.42, .72);
        var bore = new Vec3(0, 0, 1);
        var lip = new Vec3(.35, 1.35, .63);
        var socket = new RynoView.Socket(lip, bore, .6f);
        var tracked = new RynoView.Flight(launch, bore, launch.subtract(bore.scale(RynoView.TAIL * .25)), .25f);
        var joined = RynoView.join(launch, bore, tracked, socket, 0, (a, b) -> true, bounds -> true);
        assertEquals(0, joined.exhaust().distanceTo(lip), 1e-7);
        assertEquals(.25f * .6f, joined.scale(), 1e-7);
        assertSame(tracked, RynoView.join(launch, bore, tracked, socket, 1, (a, b) -> false, bounds -> true));
        assertSame(tracked, RynoView.join(launch, bore, tracked, socket, 1, (a, b) -> true, bounds -> false));
        assertSame(tracked, RynoView.join(launch, bore, tracked, socket, RynoView.JOIN_TICKS,
                (a, b) -> true, bounds -> true));
        assertSame(tracked, RynoView.join(launch, bore, tracked, null, 0, (a, b) -> true, bounds -> true));
    }

    private static Matrix4f projection(int fov, float aspect) {
        return new Matrix4f().perspective((float) Math.toRadians(fov), aspect, .05f, 160);
    }

    private static void assertClearReticle(Matrix4f projection, Matrix4f fit, RynoView.Pose pose) {
        for (int i = 0; i < pose.vertices().length; i += 3) {
            var v = new Vector3f(pose.vertices()[i], pose.vertices()[i + 1], pose.vertices()[i + 2]);
            assertTrue(fit.transformPosition(new Vector3f(v)).z < -.25f);
            assertTrue(projection.transformProject(v).y < -.09f, "Take-out and ready model stay below aim center");
        }
    }

    private static void joinsHandProjection(Matrix4f hand, Matrix4f world, Matrix4f fit, RynoView.Pose pose, boolean left) {
        var direction = new Vec3(0, 0, -1);
        Vec3 accepted = new Vec3(left ? -.24 : .24, -.25, -.72);
        for (int barrel = 1; barrel <= RynoBallistics.SALVO_SIZE; barrel++) {
            var socket = RynoView.liftSocket(hand, new Matrix4f(world).invert(), fit, pose, barrel,
                    Vec3.ZERO, direction, accepted);
            assertNotNull(socket);
            var actual = world.transformProject(socket.lip().toVector3f());
            var expected = new Matrix4f(hand).mul(fit).transformProject(new Vector3f(pose.sockets()[barrel]));
            assertEquals(expected.x, actual.x, 1e-5f);
            assertEquals(expected.y, actual.y, 1e-5f);
            assertTrue(socket.bore().dot(direction) > .85);
            var nativeFlight = new RynoView.Flight(accepted, direction, accepted, RynoBallistics.modelScale(0));
            var launch = RynoView.join(accepted, direction, nativeFlight, socket, 0, (a, b) -> true, bbox -> true);
            assertEquals(0, launch.exhaust().distanceTo(socket.lip()), 1e-6);
        }
    }

    private static void verifyWorldPalms(RynoView.Pose pose) {
        for (int arm : new int[]{-1, 1}) {
            for (boolean slim : new boolean[]{true, false}) {
                for (float pitch : new float[]{-38, 0, 38}) {
                    for (float bodyYaw : new float[]{25, 115}) {
                        // Vanilla neutral/scoped head aim and the hand layer's own wrist offset.
                        float y = (float) Math.toRadians(bodyYaw), p = (float) Math.toRadians(pitch);
                        var physical = new Matrix4f().rotateY((float) Math.PI - y).scale(-.9375f, -.9375f, .9375f)
                                .translate(0, -1.501f, 0).translate(-arm * (slim ? 4.5f : 5) / 16, (slim ? 2.5f : 2) / 16, 0)
                                .rotateY(-arm * .30f).rotateX(-(float) Math.PI / 2 + p + .1f)
                                .rotateX(-(float) Math.PI / 2).rotateY((float) Math.PI).translate(arm / 16f, .125f, -.625f);
                        float resolved = bodyYaw + 27;
                        var mesh = new Matrix4f(physical).rotate(RynoView.palmCorrection(physical, resolved, pitch))
                                .scale((float) RynoAim.PALM_SCALE);
                        assertEquals(physical.getTranslation(new Vector3f()), mesh.getTranslation(new Vector3f()));
                        var direction = new Vector3f(0, 0, 1).rotateX(p).rotateY((float) Math.toRadians(-resolved));
                        for (int barrel = 1; barrel <= RynoBallistics.SALVO_SIZE; barrel++) {
                            var socket = RynoView.worldSocket(mesh, pose, barrel, Vec3.ZERO, 1);
                            assertTrue(socket.bore().dot(RynoView.vec(direction)) > .99999);
                            assertTrue(socket.lip().distanceTo(RynoView.vec(physical.getTranslation(new Vector3f()))) < .8);
                        }
                        assertEquals(.65625, mesh.transformDirection(new Vector3f(0, 0, 1)).length(), 1e-5);
                    }
                }
            }
        }
    }

    private static float coverage(Matrix4f view, float[] vertices, int[] indices) {
        int width = 128, height = 80;
        boolean[] occupied = new boolean[width * height];
        List<Vector3f> clip = new ArrayList<>(vertices.length / 3);
        for (int i = 0; i < vertices.length; i += 3) {
            clip.add(view.transformProject(new Vector3f(vertices[i], vertices[i + 1], vertices[i + 2])));
        }
        for (int i = 0; i < indices.length; i += 3) {
            var a = clip.get(indices[i]);
            var b = clip.get(indices[i + 1]);
            var c = clip.get(indices[i + 2]);
            int x0 = Math.max(0, pixel(Math.min(a.x, Math.min(b.x, c.x)), width));
            int x1 = Math.min(width - 1, pixel(Math.max(a.x, Math.max(b.x, c.x)), width) + 1);
            int y0 = Math.max(0, pixel(Math.min(a.y, Math.min(b.y, c.y)), height));
            int y1 = Math.min(height - 1, pixel(Math.max(a.y, Math.max(b.y, c.y)), height) + 1);
            for (int y = y0; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) {
                    float px = 2 * (x + .5f) / width - 1;
                    float py = 2 * (y + .5f) / height - 1;
                    float ab = edge(a, b, px, py), bc = edge(b, c, px, py), ca = edge(c, a, px, py);
                    if (ab > 0 && bc > 0 && ca > 0 || ab < 0 && bc < 0 && ca < 0) occupied[y * width + x] = true;
                }
            }
        }
        int visible = 0;
        for (boolean value : occupied) if (value) visible++;
        return (float) visible / occupied.length;
    }

    private static int pixel(float ndc, int size) { return (int) Math.floor((ndc + 1) * size / 2); }

    private static float edge(Vector3f a, Vector3f b, float x, float y) {
        return (x - a.x) * (b.y - a.y) - (y - a.y) * (b.x - a.x);
    }
}
