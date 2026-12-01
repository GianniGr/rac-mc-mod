package com.github.giannigr.racmc.client.effect;

import com.github.giannigr.racmc.effect.EffectRuntime.Geometry;
import com.github.giannigr.racmc.effect.EffectSignal.Point;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class AmmoCrateEffectGeometryTest {
    @Test void runtimeRotationKeepsSourceEulerOrderAcrossImportedCoordinateBasis() {
        var angles = new Point(.34, 1.17, -2.13);
        var sourceVertex = new Vector3f(-.32f, .18f, .27f);
        var sourceWorld = new Matrix3f()
                .rotationZ((float) angles.z()).rotateY((float) angles.y()).rotateX((float) angles.x())
                .transform(new Vector3f(sourceVertex));
        var expected = new Vector3f(sourceWorld.x, sourceWorld.z, -sourceWorld.y);
        var imported = new Vector3f(sourceVertex.x, sourceVertex.z, -sourceVertex.y);
        var actual = EffectWorldRenderer.meshRotation(Geometry.SOURCE_EULER_MESH, angles).transform(imported);
        assertEquals(expected.x, actual.x, 1e-6);
        assertEquals(expected.y, actual.y, 1e-6);
        assertEquals(expected.z, actual.z, 1e-6);
    }
}
