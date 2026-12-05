package com.github.giannigr.racmc.gameplay.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.gameplay.collision.TriangleSweep.Status;
import java.util.List;
import java.util.function.DoubleFunction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class TriangleSweepTest {
    @Test
    void rotatingFaceContactsBetweenClearEndpoints() {
        var face = new Triangle(new Vec3(1.48, 0, -.10), new Vec3(1.54, 0, .10), new Vec3(1.54, .35, 0));
        var mesh = new TriangleMesh(List.of(vertical(2), vertical(1.52)));
        double turn = Math.toRadians(30);
        DoubleFunction<Triangle> rotation = t -> rotate(face, turn * (t - .5));
        for (double endpoint : new double[]{0, 1}) {
            assertEquals(Status.CLEAR, new TriangleSweep(mesh).face(t -> rotation.apply(endpoint), 0).status());
        }
        var result = new TriangleSweep(mesh).face(rotation, 1.6 * turn);
        assertEquals(Status.CONTACT, result.status());
        assertEquals(1, result.face());
        assertTrue(result.sample() > 0 && result.sample() < 1);
        assertEquals(Status.CLEAR, new TriangleSweep(new TriangleMesh(List.of(vertical(1.8))))
                .face(rotation, 1.6 * turn).status());
    }

    @Test
    void aTouchingOrCoplanarFaceDoesNotCertifyClearance() {
        var face = vertical(1);
        var sweep = new TriangleSweep(new TriangleMesh(List.of(face)));
        assertEquals(Status.UNRESOLVED, sweep.face(t -> face, 0).status());
        assertEquals(Status.UNRESOLVED, sweep.face(t -> face, 1).status());
        assertEquals(Status.UNRESOLVED, sweep.face(t -> face, 1).status());
    }

    private static Triangle vertical(double x) {
        return new Triangle(new Vec3(x, .04, -.08), new Vec3(x, .04, .08), new Vec3(x, .20, 0));
    }

    private static Triangle rotate(Triangle face, double angle) {
        double cos = Math.cos(angle), sin = Math.sin(angle);
        return new Triangle(rotate(face.a(), cos, sin), rotate(face.b(), cos, sin), rotate(face.c(), cos, sin));
    }

    private static Vec3 rotate(Vec3 point, double cos, double sin) {
        return new Vec3(point.x * cos - point.z * sin, point.y, point.x * sin + point.z * cos);
    }
}
