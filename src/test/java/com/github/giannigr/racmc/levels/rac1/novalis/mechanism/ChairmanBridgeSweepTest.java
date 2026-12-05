package com.github.giannigr.racmc.levels.rac1.novalis.mechanism;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.games.rac1.asset.level.ChairmanBridgeTriangleFixture;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import java.util.List;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

class ChairmanBridgeSweepTest {
    @Test
    void eitherHalfHoldsOnAnEditOrBodyVolumeMissedByBothEndpoints() {
        var geometry = ChairmanBridgeTriangleFixture.geometry();
        var empty = new TriangleMesh(List.of());
        var start = new TriangleMesh(geometry.frame(1).faces());
        var end = new TriangleMesh(geometry.frame(0).faces());
        for (var face : geometry.frame(.5).faces()) {
            var center = face.a().add(face.b()).add(face.c()).scale(1.0 / 3);
            var occupied = new AABB(center, center).inflate(.02);
            assertFalse(start.overlaps(occupied));
            assertFalse(end.overlaps(occupied));
            assertFalse(ChairmanBridgeSweep.clear(empty, geometry, List.of(occupied), 1, 0, 0));
            assertTrue(ChairmanBridgeSweep.clear(empty, geometry, List.of(occupied.move(0, 10, 0)), 1, 0, 0));
        }
    }

    @Test
    void oldAndNewTerrainFacesAndIntermediateArcAreCheckedWithoutExclusion() {
        var geometry = ChairmanBridgeTriangleFixture.geometry();
        for (double raise : new double[] {1, .5, 0}) {
            Triangle face = geometry.frame(raise).faces().getFirst();
            var terrain = new TriangleMesh(List.of(face));
            assertFalse(ChairmanBridgeSweep.clear(terrain, geometry, List.of(), 1, 0, 0));
        }
    }
}
