package com.github.giannigr.racmc.client.walloper;

import com.github.giannigr.racmc.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.item.weapon.walloper.WalloperPunch;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class WalloperViewTest {
    public static void verifyRetailFit(Rac1AnimatedAsset art) {
        var idle = WalloperView.pose(art, 1, 0);
        float[] ages = {Float.POSITIVE_INFINITY, .5f, 2, 4, 5, 6, 7, 9.5f, 13, 16.9f};
        for (boolean left : new boolean[]{true, false}) {
            for (float aspect : new float[]{4f / 3, 16f / 9, 21f / 9}) {
                for (int fov : new int[]{60, 70, 90}) {
                    var lens = new Matrix4f().perspective((float) Math.toRadians(fov), aspect, .05f, 100);
                    for (float age : ages) {
                        var pose = WalloperView.at(art, idle, age, Float.POSITIVE_INFINITY);
                        var hand = WalloperView.firstPerson(lens, left, age, 0);
                        checkProjection(art, pose, hand, lens, left, fov + "/" + aspect + "/" + age + "/" + left);
                    }
                    var draw = WalloperView.at(art, idle, Float.POSITIVE_INFINITY, .14f);
                    checkProjection(art, draw, WalloperView.firstPerson(lens, left, Float.POSITIVE_INFINITY, .25f),
                            lens, left, fov + "/" + aspect + "/equip/" + left);
                }
            }
        }
        var contact = WalloperView.at(art, idle, WalloperPunch.FIRST_CONTACT_TICK, 0);
        var peak = WalloperView.at(art, idle, WalloperPunch.LAST_CONTACT_TICK, 0);
        assertTrue(contact.fist().z > idle.fist().z + .13);
        assertTrue(peak.fist().z > idle.fist().z + .17);
    }

    private static void checkProjection(Rac1AnimatedAsset art, WalloperView.Sample sample, Matrix4f hand,
                                        Matrix4f lens, boolean left, String label) {
        var clip = new Matrix4f(lens).mul(hand);
        var vertices = sample.vertices();
        var projected = new Vector3f[vertices.length / 3];
        for (int i = 0; i < projected.length; i++) {
            int at = i * 3;
            var vertex = new Vector3f(vertices[at], vertices[at + 1], vertices[at + 2]);
            assertTrue(hand.transformPosition(new Vector3f(vertex)).z < -.25f, () -> "Eye plane: " + label);
            projected[i] = clip.transformProject(vertex);
        }
        int[] indices = art.mesh().indices();
        float distance = Float.POSITIVE_INFINITY;
        for (int i = 0; i < indices.length; i += 3) {
            var a = projected[indices[i]];
            var b = projected[indices[i + 1]];
            var c = projected[indices[i + 2]];
            float ab = a.x * b.y - a.y * b.x, bc = b.x * c.y - b.y * c.x, ca = c.x * a.y - c.y * a.x;
            if (Math.abs(ab + bc + ca) > 1e-8
                    && (ab >= 0 && bc >= 0 && ca >= 0 || ab <= 0 && bc <= 0 && ca <= 0)) distance = 0;
            distance = Math.min(distance, Math.min(edgeDistance(a, b), Math.min(edgeDistance(b, c), edgeDistance(c, a))));
        }
        assertTrue(distance > .065f, "Reticle clearance " + distance + " for " + label);
        var fist = clip.transformProject(new Vector3f(sample.fist()));
        assertTrue(Math.abs(fist.x) < .96f && fist.y > -.99f && fist.y < -.09f, "Fist cropped: " + label + " " + fist);
        assertEquals(left, fist.x < 0, "Fist crossed the center");
        for (boolean slim : new boolean[]{true, false}) {
            var arm = new Matrix4f(hand).mul(WalloperView.firstPersonArm(left, slim));
            int sign = left ? -1 : 1;
            float center = -sign * (slim ? .5f : 1) / 16;
            float radius = (slim ? 1.75f : 2.25f) / 16;
            for (float x : new float[]{center - radius, center + radius})
                for (float y : new float[]{-2.25f / 16, 10.25f / 16})
                    for (float z : new float[]{-2.25f / 16, 2.25f / 16}) {
                        var corner = arm.transformPosition(new Vector3f(x, y, z));
                        assertTrue(corner.z < -.08f, "Sleeve crosses near plane: " + label + " " + corner);
                        assertTrue(lens.transformProject(corner).y < -.32f, "Sleeve overlaps reticle: " + label);
                    }
        }
    }

    private static float edgeDistance(Vector3f a, Vector3f b) {
        float x = b.x - a.x, y = b.y - a.y;
        float n = x * x + y * y;
        float t = n > 0 ? Math.clamp(-(a.x * x + a.y * y) / n, 0, 1) : 0;
        return (float) Math.hypot(a.x + x * t, a.y + y * t);
    }

    @Test void wristFitsNativeInputSocketsOnBothModels() {
        for (int sign : new int[]{-1, 1}) for (boolean slim : new boolean[]{false, true}) {
            var nativePart = new Matrix4f().translate(slim ? sign * .5f / 16 : 0, 0, 0)
                    .rotateX(-(float) Math.PI / 2).rotateY((float) Math.PI)
                    .translate(sign / 16f, .125f, -.625f);
            var fit = nativePart.mul(WalloperView.thirdPerson(sign < 0, slim));
            var wrist = fit.transformPosition(new Vector3f());
            assertEquals(-sign * (slim ? .5 : 1) / 16, wrist.x, 1e-6);
            assertEquals(slim ? .48 : .50, wrist.y, 1e-6);
            assertEquals(0, wrist.z, 1e-6);
            var throughPalm = fit.transformDirection(new Vector3f(0, 0, 1));
            assertEquals(WalloperView.PALM_SCALE, throughPalm.y, 1e-6);
            assertTrue(fit.determinant3x3() > 0, "Never reflect the source mesh");
        }
    }
}
