package com.github.giannigr.racmc.presentation.client.taunter;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class TaunterViewTest {
    public static void verifyRetailFit(Rac1AnimatedAsset art) {
        var idle = TaunterView.sample(art, 1, 0);
        assertEquals(.253125, idle.horn().x, 1e-5);
        assertEquals(0, idle.horn().y, 2e-5);
        assertEquals(.601908, idle.horn().z, 1e-5);
        var times = art.animations()[3].sourceTiming().sourceSeconds();
        var poses = new TaunterView.Sample[times.length + 1];
        poses[0] = idle;
        for (int i = 0; i < times.length; i++) poses[i + 1] = TaunterView.sample(art, 3, times[i]);
        for (int side : new int[]{-1, 1}) {
            for (float aspect : new float[]{4f / 3, 16f / 9, 21f / 9}) {
                for (int fov : new int[]{60, 70, 90}) {
                    var projection = perspective(fov, aspect);
                    var fit = TaunterView.firstPerson(projection, side < 0, idle, poses);
                    assertNotNull(fit);
                    var clip = new Matrix4f(projection).mul(fit);
                    for (var pose : poses) {
                        var horn = clip.transformProject(new Vector3f(pose.horn()));
                        assertTrue(side * horn.x > .15f && side * horn.x < .85f && horn.y > -.85f && horn.y < -.15f);
                        float inward = 1, outward = -1, low = 1, high = -1;
                        for (int index : art.mesh().indices()) {
                            int i = index * 3;
                            var vertex = new Vector3f(pose.vertices()[i], pose.vertices()[i + 1], pose.vertices()[i + 2]);
                            assertTrue(fit.transformPosition(new Vector3f(vertex)).z < -.27f);
                            clip.transformProject(vertex);
                            assertTrue(side * vertex.x > .11f && vertex.y < -.09f, "Reticle stays clear");
                            inward = Math.min(inward, side * vertex.x);
                            outward = Math.max(outward, side * vertex.x);
                            low = Math.min(low, vertex.y);
                            high = Math.max(high, vertex.y);
                        }
                        assertTrue(outward - inward > .1 && high - low > .13, "Readable held silhouette");
                    }
                }
            }
        }
    }

    @Test void worldPalmRemainsUprightAndPointsThroughTheHorn() {
        for (int side : new int[]{-1, 1}) {
            for (double width : new double[]{.29, .32}) { // slim and classic pre-animated palm sockets
                var socket = new Matrix4f().translation((float) (side * width), 1.15f, .31f)
                        .rotateY(side * .51f).rotateX(-1.83f).rotateZ(side * .23f).scale(.9375f);
                for (float pitch : new float[]{-75, 0, 68}) {
                    float yaw = 132;
                    var hold = new Matrix4f(socket).rotate(TaunterView.palmCorrection(socket, yaw, pitch))
                            .scale(TaunterView.PALM_SCALE);
                    assertEquals(socket.getTranslation(new Vector3f()), hold.getTranslation(new Vector3f()));
                    var axis = hold.transformDirection(new Vector3f(0, 0, 1));
                    assertEquals(.9375f * TaunterView.PALM_SCALE, axis.length(), 1e-6);
                    assertEquals(1, Vec3.directionFromRotation(pitch, yaw).normalize()
                            .dot(TaunterView.vec(axis.normalize())), 1e-6);
                    assertTrue(hold.transformDirection(new Vector3f(1, 0, 0)).y > 0);
                    assertTrue(hold.determinant3x3() > 0);
                }
            }
        }
    }

    @Test void worldRingStartsAtTheHandProjectionPixelWithTheSameAxis() {
        var hand = perspective(70, 16f / 9);
        var world = perspective(97, 16f / 9).rotateZ(.071f);
        var camera = new Vec3(8, 52, -6);
        for (int side : new int[]{-1, 1}) {
            var horn = new Vector3f(side * .44f, -.34f, -1.6f);
            var axis = new Vector3f(-side * .2f, .03f, -1).normalize();
            var lifted = TaunterView.lift(hand, new Matrix4f(world).invert(), horn, axis, camera, new Quaternionf());
            assertNotNull(lifted);
            var offset = lifted.origin().subtract(camera);
            assertEquals(-.90, offset.z, 1e-6);
            var actual = world.transformProject(new Vector3f((float) offset.x, (float) offset.y, (float) offset.z));
            var expected = hand.transformProject(new Vector3f(horn));
            assertEquals(expected.x, actual.x, 1e-6);
            assertEquals(expected.y, actual.y, 1e-6);
            assertEquals(1, lifted.axis().dot(TaunterView.vec(axis)), 1e-6);
        }
    }

    private static Matrix4f perspective(float fov, float aspect) {
        return new Matrix4f().perspective((float) Math.toRadians(fov), aspect, .05f, 400);
    }
}
