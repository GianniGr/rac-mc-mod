package com.github.giannigr.racmc.presentation.client.drone;

import com.github.giannigr.racmc.games.rac1.asset.drone.DroneArt;
import com.github.giannigr.racmc.gameplay.weapons.HandPoseSnapshot;
import com.github.giannigr.racmc.gameplay.weapons.WeaponDefinition.Vector;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class DroneFitTest {
    public static void checkRetail(DroneArt.Media art) {
        var sample = DroneFit.sample(art.held(), 1, false);
        var flight = DroneFit.sample(art.drone(), 0, true);
        assertEquals(-.136436, flight.trails()[0].x, 1e-5);
        assertEquals(.048916, flight.trails()[0].z, 1e-5);
        assertEquals(-.048916, flight.trails()[1].z, 1e-5);
        float min = Float.POSITIVE_INFINITY, max = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < sample.vertices().length; i += 3) {
            min = Math.min(min, sample.vertices()[i]);
            max = Math.max(max, sample.vertices()[i]);
        }
        assertEquals(-.164632, min, 1e-5);
        assertEquals(.612813, max, 1e-5);
        assertEquals(.452, (max - min) * DroneFit.PALM_SCALE * .9375, .001);
        assertTrue(Math.abs(max - DroneFit.socket().x) < .02, "Release at the measured front edge");

        for (boolean left : new boolean[]{true, false}) {
            int side = left ? -1 : 1;
            for (float aspect : new float[]{4f / 3, 16f / 9, 21f / 9}) {
                for (int fov : new int[]{60, 70, 90}) {
                    var projection = perspective(fov, aspect);
                    var fit = DroneFit.firstPerson(projection, left, sample);
                    assertNotNull(fit);
                    var clip = new Matrix4f(projection).mul(fit);
                    var socket = clip.transformProject(DroneFit.socket());
                    assertEquals(side * DroneFit.SIDE, socket.x, 1e-5);
                    assertEquals(DroneFit.HEIGHT, socket.y, 1e-5);
                    for (int frame = 0; frame < 3; frame++) {
                        var motion = switch (frame) {
                            case 0 -> new Matrix4f();
                            case 1 -> new Matrix4f().translate(0, -.16f, 0).rotateX((float) Math.toRadians(13));
                            default -> new Matrix4f().translate(0, .04f, 0).rotateX((float) Math.toRadians(-4));
                        };
                        clip = new Matrix4f(projection).mul(motion).mul(fit);
                        var release = clip.transformProject(DroneFit.socket());
                        assertTrue(Math.abs(release.x) < .96 && Math.abs(release.y) < .98,
                                "Socket stays visible through equip and deploy");
                        float minX = 1, maxX = -1, minY = 1, maxY = -1;
                        for (int index : art.held().mesh().indices()) {
                            int i = index * 3;
                            var point = clip.transformProject(new Vector3f(sample.vertices()[i],
                                    sample.vertices()[i + 1], sample.vertices()[i + 2]));
                            assertTrue(point.isFinite() && side * point.x > .045,
                                    "Indexed silhouette intersects the aim center");
                            minX = Math.min(point.x, minX);
                            maxX = Math.max(point.x, maxX);
                            minY = Math.min(point.y, minY);
                            maxY = Math.max(point.y, maxY);
                        }
                        assertTrue(maxX - minX > .10 && maxY - minY > .15, "Readable held silhouette");
                    }
                }
            }
        }
    }

    @Test void worldPalmUsesBothAnimatedSkinSocketsAndTracksAim() {
        for (boolean slim : new boolean[]{false, true}) {
            for (boolean left : new boolean[]{false, true}) {
                var snapshot = HandPoseSnapshot.standing(new Vector(0, 0, 0), 33, 99, -10, left, slim, 1);
                for (float tilt : new float[]{-72, 0, 66}) {
                    var wrist = new Matrix4f().translation((float) (snapshot.pivot().x() / 16),
                            1.15f - tilt * .002f, .24f).rotateY(.6f).rotateX(.9f + tilt / 100).scale(.9375f);
                    var held = new Matrix4f(wrist).mul(DroneFit.palm(wrist, 132, tilt, true));
                    assertEquals(wrist.getTranslation(new Vector3f()), held.getTranslation(new Vector3f()));
                    var forward = held.transformDirection(new Vector3f(1, 0, 0));
                    assertEquals(.62 * .9375, forward.length(), 1e-5);
                    assertEquals(1, Vec3.directionFromRotation(tilt, 132)
                            .dot(DroneFit.vector(forward.normalize())), 1e-4);
                    assertTrue(held.determinant3x3() > 0);
                }
            }
        }
    }

    @Test void launchSocketUsesTheSameScreenPointAtAcceptedWorldDepth() {
        var hand = perspective(70, 16f / 9);
        var world = perspective(98, 16f / 9).rotateZ(.071f).rotateX(-.27f).rotateY(.31f);
        var eye = new Vec3(8, 52, -6);
        var forward = new Vec3(.28, -.24, -.93).normalize();
        var accepted = eye.add(forward.scale(.86)).add(.19, -.22, .03);
        for (int side : new int[]{-1, 1}) {
            var screen = hand.transformProject(new Vector3f(side * .65f, -.40f, -1.6f));
            var lifted = DroneFit.lift(screen, new Matrix4f(world).invert(), eye, forward, accepted);
            assertNotNull(lifted);
            Vec3 offset = lifted.subtract(eye);
            assertEquals(accepted.subtract(eye).dot(forward), offset.dot(forward), 1e-5);
            var projected = world.transformProject(new Vector3f((float) offset.x, (float) offset.y, (float) offset.z));
            assertEquals(screen.x, projected.x, 1e-5);
            assertEquals(screen.y, projected.y, 1e-5);
        }
        assertNull(DroneFit.lift(new Vector3f(1, 0, 0), new Matrix4f(world).invert(), eye, forward, accepted));
    }

    private static Matrix4f perspective(float fov, float aspect) {
        return new Matrix4f().perspective((float) Math.toRadians(fov), aspect, .05f, 400);
    }
}
