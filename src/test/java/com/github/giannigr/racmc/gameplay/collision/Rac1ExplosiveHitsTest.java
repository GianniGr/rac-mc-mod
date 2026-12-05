package com.github.giannigr.racmc.gameplay.collision;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class Rac1ExplosiveHitsTest {
    @Test void blastMustReachARealImportedFaceRatherThanItsBoundingBox() {
        var geometry = Rac1ExplosiveHits.Geometry.prepare(new TriangleMesh(List.of()), List.of(face(0)));
        var origin = new Vec3(-.5, .45, .45);
        assertNull(geometry.exposed(origin, origin, .49, end -> geometry.intact().clip(origin, end).orElse(null)));
        var contact = geometry.exposed(origin, origin, .51, end -> geometry.intact().clip(origin, end).orElse(null));
        assertNotNull(contact);
        assertEquals(0, contact.hit().point().distanceTo(new Vec3(0, .45, .45)), 1e-12);
        assertTrue(contact.stillExposed(end -> geometry.intact().clip(origin, end).orElse(null)));
        assertFalse(contact.stillExposed(end -> geometry.baked().clip(origin, end).orElse(null)));

        var outsideFace = new Vec3(-.1, .95, .95);
        assertTrue(geometry.bounds().inflate(.3).contains(outsideFace));
        assertNull(geometry.exposed(outsideFace, outsideFace, .3,
                end -> geometry.intact().clip(outsideFace, end).orElse(null)));
    }

    @Test void blastCannotReachReceiverThroughNearerBakedOrUnavailableCollision() {
        var baked = new TriangleMesh(List.of(face(-.25)));
        var geometry = Rac1ExplosiveHits.Geometry.prepare(baked, List.of(face(0)));
        var origin = new Vec3(-.5, .25, .25);
        assertNull(geometry.exposed(origin, origin, 1, end -> geometry.intact().clip(origin, end).orElse(null)));
        assertNull(geometry.exposed(origin, origin, 1, end -> null));
        var otherSide = new Vec3(.1, .25, .25);
        assertNotNull(geometry.exposed(otherSide, otherSide, 1,
                end -> geometry.intact().clip(otherSide, end).orElse(null)));
    }

    private static TriangleMesh.Triangle face(double x) {
        return new TriangleMesh.Triangle(new Vec3(x, 0, 0), new Vec3(x, 1, 0), new Vec3(x, 0, 1));
    }
}
