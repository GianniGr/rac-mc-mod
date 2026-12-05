package com.github.giannigr.racmc.presentation.client.tesla;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class TeslaClawViewTest {
    /** Called with the indexed class-177 geometry from each full-image-verified retail fixture. */
    public static void checkRetailFit(Rac1AnimatedAsset art) {
        var idle = TeslaClawView.pose(art, 1, 0);
        var draw = new TeslaClawView.Sample[5];
        for (int i = 0; i < draw.length; i++) draw[i] = TeslaClawView.pose(art, 0, .30f + .15f * i);
        assertEquals(1.030163, idle.emitter().z, 1e-5);
        assertEquals(.053892, idle.emitter().x, 1e-5);
        for (boolean left : new boolean[]{true, false}) {
            for (float aspect : new float[]{4f / 3, 16f / 9, 21f / 9}) {
                for (int fov : new int[]{30, 70, 110}) {
                    var projection = perspective(fov, aspect);
                    var fit = TeslaClawView.firstPerson(projection, left, idle);
                    assertNotNull(fit);
                    var lip = projection.transformProject(fit.transformPosition(new Vector3f(idle.emitter())));
                    assertEquals(left ? -TeslaClawView.SIDE : TeslaClawView.SIDE, lip.x, 1e-6);
                    assertEquals(TeslaClawView.HEIGHT, lip.y, 1e-6);
                    var clip = new Matrix4f(projection).mul(fit);
                    float lowX = 1, highX = -1, lowY = 1, highY = -1;
                    for (int index : art.mesh().indices()) {
                        int at = index * 3;
                        var vertex = new Vector3f(idle.vertices()[at], idle.vertices()[at + 1], idle.vertices()[at + 2]);
                        assertTrue(fit.transformPosition(new Vector3f(vertex)).z <= -.279f);
                        if (vertex.z < .64f) continue;
                        clip.transformProject(vertex);
                        lowX = Math.min(vertex.x, lowX);
                        highX = Math.max(vertex.x, highX);
                        lowY = Math.min(vertex.y, lowY);
                        highY = Math.max(vertex.y, highY);
                    }
                    assertTrue(lowX > -.95f && highX < .95f && lowY > -.95f && highY < .95f,
                            "Front silhouette within the view, " + left + "/" + aspect + "/" + fov
                                    + " bounds: " + lowX + "," + highX + "," + lowY + "," + highY);
                    assertTrue(highX - lowX > .07 && highY - lowY > .09, "Front silhouette remains readable");
                    assertTrue(left ? highX < -.05f : lowX > .05f, "Claw front stays off the reticle");
                    for (int i = 0; i < draw.length; i++) {
                        var emitter = clip.transformProject(new Vector3f(draw[i].emitter()));
                        assertTrue(emitter.isFinite() && Math.abs(emitter.x) < .95f && Math.abs(emitter.y) < .95f,
                                "Draw emitter remains visible after warm-up: " + left + "/" + aspect + "/" + fov
                                        + " sample " + i + " " + emitter);
                    }
                }
            }
        }
    }

    @Test void worldPalmKeepsEitherHandGripAndAlignsToView() {
        for (int side : new int[]{-1, 1}) {
            for (float pitch : new float[]{-75, 0, 68}) {
                float yaw = 132;
                var grip = new Matrix4f().translation(side * .32f, 1.15f, .31f)
                        .rotateY(side * .51f).rotateX(-1.83f).rotateZ(side * .23f).scale(.9375f);
                var carry = new Matrix4f(grip).rotate(TeslaClawView.palmCorrection(grip, yaw, pitch))
                        .scale(TeslaClawView.PALM_SCALE);
                assertEquals(grip.getTranslation(new Vector3f()), carry.getTranslation(new Vector3f()));
                var bore = carry.transformDirection(new Vector3f(0, 0, 1));
                assertEquals(.62 * .9375, bore.length(), 1e-6);
                var facing = Vec3.directionFromRotation(pitch, yaw).normalize();
                assertEquals(1, facing.dot(TeslaClawView.vec(bore.normalize())), 1e-6);
                assertTrue(carry.transformDirection(new Vector3f(1, 0, 0)).y > 0);
                assertTrue(carry.determinant3x3() > 0, "Original mesh is never reflected");
            }
        }
    }

    @Test void handEmitterLiftsToSameScreenPixelUnderDifferentWorldProjection() {
        var hand = perspective(70, 16f / 9);
        var world = perspective(103, 16f / 9).rotateZ(.071f).rotateX(-.27f).rotateY(.31f);
        var camera = new Vec3(8, 52, -6);
        var forward = new Vec3(.28, -.24, -.93).normalize();
        var start = camera.add(forward.scale(.46)).add(.19, -.22, .03);
        for (int side : new int[]{-1, 1}) {
            var emitter = new Vector3f(side * .65f, -.40f, -1.6f);
            var lifted = TeslaClawView.lift(hand, new Matrix4f(world).invert(), emitter, camera, forward, start);
            assertNotNull(lifted);
            var offset = lifted.subtract(camera);
            assertEquals(start.subtract(camera).dot(forward), offset.dot(forward), 1e-6);
            var actual = world.transformProject(new Vector3f((float) offset.x, (float) offset.y, (float) offset.z));
            var expected = hand.transformProject(new Vector3f(emitter));
            assertEquals(expected.x, actual.x, 1e-6);
            assertEquals(expected.y, actual.y, 1e-6);
        }
        assertNull(TeslaClawView.lift(hand, new Matrix4f(world).invert(), new Vector3f(1, 0, 1), camera, forward, start));
    }

    @Test void beamJoinStopsAtNativePathAndFallsBackAroundObstructions() {
        var start = new Vec3(.25, -.25, -.46);
        var end = new Vec3(.35, -.31, -6);
        var eye = Vec3.ZERO;
        var camera = new Vec3(0, 0, .2);
        var emitter = start.add(-.16, .15, .02);
        var join = TeslaClawBeamJoin.choose(start, end, emitter, camera, eye, (a, b) -> true);
        assertNotNull(join);
        assertEquals(emitter, join.point(start, 0));
        assertEquals(end, join.point(end, end.distanceTo(start)));
        assertEquals(start.lerp(end, .5), join.point(start.lerp(end, .5), end.distanceTo(start) / 2));
        assertTrue(join.covers(0, end.distanceTo(start)));
        assertFalse(join.covers(TeslaClawBeamJoin.CHAIN_POINTS - 1, end.distanceTo(start)));
        for (Vec3 viewpoint : new Vec3[]{eye, camera}) {
            assertNull(TeslaClawBeamJoin.choose(start, end, emitter, camera, eye, (a, b) -> !a.equals(viewpoint)));
        }
        assertNull(TeslaClawBeamJoin.choose(start, end, emitter, camera, eye, (a, b) -> !b.equals(start)));
        assertNull(TeslaClawBeamJoin.choose(start, end, emitter.add(2, 0, 0), camera, eye, (a, b) -> true));
        // A wall that leaves both endpoints and the lateral transfer clear can still cut the curved strip.
        assertNull(TeslaClawBeamJoin.choose(start, end, emitter, camera, eye,
                (a, b) -> b.z > -.61 || b.x >= .22));
        assertNull(TeslaClawBeamJoin.choose(start, start.add(0, 0, -.2), emitter, camera, eye, (a, b) -> true));
    }

    private static Matrix4f perspective(float fov, float aspect) {
        return new Matrix4f().perspective((float) Math.toRadians(fov), aspect, .05f, 400);
    }
}
