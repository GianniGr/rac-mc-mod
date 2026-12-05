package com.github.giannigr.racmc.levels.rac1.kerwan;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class KerwanTowerPreviewTest {
    @Test
    void overlappingBoundsDoNotStopSeparatedMoverFaces() {
        var first = placed(new Triangle(Vec3.ZERO, new Vec3(1, 0, 0), new Vec3(0, 0, 1)));
        var second = placed(new Triangle(new Vec3(.75, 0, .75), new Vec3(1.75, 0, .75), new Vec3(.75, 0, 1.75)));
        assertTrue(first.bounds().intersects(second.bounds()));
        assertFalse(KerwanTowerPreview.hullsMeet(first, Vec3.ZERO, second));
        assertFalse(KerwanTowerPreview.hullsMeet(first, new Vec3(.1, 0, 0), second));
    }

    @Test
    void acceptsClearEndpointsButHoldsWhenTheMoveCrossesTheOtherHull() {
        var triangle = new Triangle(Vec3.ZERO, new Vec3(0, 0, 1), new Vec3(0, 1, 0));
        var mover = placed(triangle);
        var offset = new Vec3(1, .1, .1);
        var other = placed(new Triangle(triangle.a().add(offset), triangle.b().add(offset), triangle.c().add(offset)));
        assertFalse(KerwanTowerPreview.hullsMeet(mover, Vec3.ZERO, other));
        assertTrue(KerwanTowerPreview.hullsMeet(mover, new Vec3(2, 0, 0), other));
    }

    @Test
    void onlyTheVerifiedLedgePairMayShareHullSpace() {
        var face = placed(new Triangle(Vec3.ZERO, new Vec3(1, 0, 0), new Vec3(0, 0, 1)));
        assertTrue(KerwanTowerPreview.hullsMeet(face, Vec3.ZERO, face));
        assertFalse(KerwanTowerPreview.blocksDeck(11, face, Vec3.ZERO, 12, face));
        assertFalse(KerwanTowerPreview.blocksDeck(12, face, Vec3.ZERO, 11, face));
        assertTrue(KerwanTowerPreview.blocksDeck(11, face, Vec3.ZERO, 13, face));
    }

    private static TriangleMesh.Placed placed(Triangle triangle) {
        var bounds = new AABB(triangle.a(), triangle.b()).minmax(new AABB(triangle.c(), triangle.c())).inflate(.001);
        return new TriangleMesh.Placed(new TriangleMesh(List.of(triangle)), Vec3.ZERO, bounds);
    }
}
