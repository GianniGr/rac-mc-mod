package com.github.giannigr.racmc.presentation.client.bomb;

import com.github.giannigr.racmc.presentation.client.bomb.BombGloveCuff.ArmFit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BombGloveArmMaskTest {
    @Test void clipsRealVanillaCuboidsButDoesNotMutateModelParts() {
        for (var fit : ArmFit.values()) {
            for (boolean sleeve : new boolean[]{false, true}) {
                var part = part(fit, sleeve);
                part.setPos(5, fit.pivotY, 0);
                part.xRot = 1;
                var prepared = BombGloveArmMask.prepare(part, fit, sleeve, 6).orElseThrow();
                assertEquals(5, prepared.faces().size());
                var vertices = prepared.faces().stream().flatMap(f -> f.vertices().stream()).toList();
                assertEquals(20, vertices.size());
                assertTrue(vertices.stream().allMatch(v -> v.y() <= 6));
                assertEquals(8, vertices.stream().filter(v -> v.y() == 6).count());
                assertEquals(5, part.x);
                assertEquals(1, part.xRot);
                assertTrue(part.visible);
                assertFalse(part.skipDraw);
            }
        }
    }

    @Test void hiddenSleeveStaysHiddenAndCustomOrWrongProfileIsNotMasked() {
        var part = part(ArmFit.SLIM_LEFT, true);
        assertTrue(BombGloveArmMask.prepare(part, ArmFit.STANDARD_LEFT, true, 6).isEmpty());
        assertTrue(BombGloveArmMask.prepare(part, ArmFit.SLIM_LEFT, false, 6).isEmpty());
        part.visible = false;
        assertTrue(BombGloveArmMask.prepare(part, ArmFit.SLIM_LEFT, true, 6).orElseThrow().faces().isEmpty());
        assertFalse(part.visible);
    }

    @Test void cameraDrawKeepsOnlyDistalVanillaSkinAndSleeveUvs() {
        for (var fit : ArmFit.values()) for (boolean sleeve : new boolean[]{false, true}) {
            var part = part(fit, sleeve);
            var strip = BombGloveArmMask.prepare(part, fit, sleeve, 2.5f, true).orElseThrow();
            assertEquals(4, strip.faces().size()); // no shoulder end-cap
            for (var face : strip.faces()) {
                assertEquals(0, Math.abs(face.ny()));
                assertTrue(face.vertices().stream().anyMatch(v -> v.y() == .75f));
                assertTrue(face.vertices().stream().anyMatch(v -> v.y() == 2.5f));
                assertTrue(face.vertices().stream().map(BombGloveCuff.Vertex::v).distinct().count() >= 2);
            }
            part.visible = false;
            assertTrue(BombGloveArmMask.prepare(part, fit, sleeve, 2.5f, true).orElseThrow().faces().isEmpty());
        }
    }

    @Test void wearingOtherGlovesTapersOnlyTheDistalStripAndPreservesUvAndCulling() {
        var cuff = new GloveSkinCuff.Profile(6, .2f, .4f, .5f, .35f);
        for (var fit : ArmFit.values()) for (boolean sleeve : new boolean[]{false, true}) {
            var part = part(fit, sleeve);
            var ordinary = BombGloveArmMask.prepare(part, fit, sleeve, 6).orElseThrow().faces();
            var tapered = BombGloveArmMask.prepare(part, fit, sleeve, 6, false, cuff).orElseThrow().faces();
            var endpoints = tapered.stream().flatMap(face -> face.vertices().stream()).filter(v -> v.y() == 6).toList();
            var expected = ordinary.stream().flatMap(face -> face.vertices().stream()).filter(v -> v.y() == 6)
                    .map(v -> cuff.seat(v, fit.centerX())).toList();
            assertEquals(expected, endpoints);
            assertEquals(9, tapered.size(), "Four joined side strips and the original shoulder cap");
            assertEquals(1, tapered.stream().filter(f -> Math.abs(f.ny()) == 1).count());
            assertTrue(tapered.stream().flatMap(f -> f.vertices().stream()).allMatch(v -> v.y() <= 6));
            assertFalse(part.skipDraw);
            assertTrue(part.visible);
        }
    }

    private static ModelPart part(ArmFit fit, boolean sleeve) {
        float grow = sleeve ? .25f : 0;
        var cube = new ModelPart.Cube(40, 16, fit.minX, -2, -2, fit.width, 12, 4,
                grow, grow, grow, false, 64, 64, Set.of(Direction.values()));
        return new ModelPart(List.of(cube), Map.of());
    }
}
