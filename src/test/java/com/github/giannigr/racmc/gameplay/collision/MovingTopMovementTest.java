package com.github.giannigr.racmc.gameplay.collision;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStoneSupport;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import org.junit.jupiter.api.Test;

class MovingTopMovementTest {
    private static final WaterworksStoneSupport STONE = new WaterworksStoneSupport(List.of(
            new TriangleMesh.Triangle(new Vec3(-1, 0, -1), new Vec3(-1, 0, 1), new Vec3(1.5, 0, -1)),
            new TriangleMesh.Triangle(new Vec3(1.5, 0, -1), new Vec3(-1, 0, 1), new Vec3(1.5, 0, 1))));

    @Test
    void landedFeetSweepAndPacketEndpointUseTheSameTop() {
        var tops = List.of(STONE.at(new Vec3(0, 1, 0)));
        var from = body(1.25, 1.5);
        var requested = new Vec3(0, -1, 0);
        var actual = TriangleMovement.resolve(null, List.of(), tops, from, requested, List.of(), false, .6).displacement();
        assertEquals(-.5, actual.y, 1e-8);
        var landed = from.move(actual);
        assertTrue(TriangleMovement.supportedByTops(tops, landed, new Vec3(0, -.001, 0)));
        assertFalse(TriangleMovement.rejectsMovingEndpoint(tops, from, landed, Vec3.ZERO));
        assertTrue(TriangleMovement.rejectsMovingEndpoint(tops, from, from.move(requested), requested.subtract(actual)));
        assertTrue(TriangleMovement.rejectsMovingEndpoint(tops, from, landed.move(0, -.2, 0), Vec3.ZERO));

        var offEdge = TriangleMovement.resolve(null, List.of(), tops, landed, new Vec3(.8, 0, 0), List.of(), true, .6);
        assertEquals(.8, offEdge.displacement().x, 1e-8);
        assertFalse(TriangleMovement.supportedByTops(tops, landed.move(offEdge.displacement()), new Vec3(0, -.01, 0)));
        assertEquals(requested, TriangleMovement.resolve(null, List.of(), List.of(), from,
                requested, List.of(), false, .6).displacement());
    }

    @Test
    void closerVanillaObstructionStillWinsOverTheMovingTop() {
        var old = body(1.25, 1.75);
        var voxel = Shapes.create(new AABB(1, 1.15, -.5, 2, 1.5, .5));
        var move = TriangleMovement.resolve(null, List.of(), List.of(STONE.at(new Vec3(0, 1, 0))),
                old, new Vec3(0, -1, 0), List.of(voxel), false, .6);
        assertEquals(-.25, move.displacement().y, 1e-8);
    }

    @Test
    void legacySolePoseCanLeaveOnlyByAClearLift() {
        var old = body(1.25, 1);
        // The real local faces sit just above the old pivot, rather than translating the entire model.
        var local = new WaterworksStoneSupport(List.of(
                new TriangleMesh.Triangle(new Vec3(-1, .005, -1), new Vec3(-1, .005, 1), new Vec3(2, .005, -1)),
                new TriangleMesh.Triangle(new Vec3(2, .005, -1), new Vec3(-1, .005, 1), new Vec3(2, .005, 1))));
        var tops = List.of(local.at(new Vec3(0, 1, 0)));
        assertTrue(TriangleMovement.supportedByTops(tops, old, new Vec3(0, -.001, 0)));
        assertFalse(TriangleMovement.rejectsMovingEndpoint(tops, old, old, Vec3.ZERO));
        assertTrue(TriangleMovement.rejectsMovingEndpoint(tops, old, old.move(.05, 0, 0), Vec3.ZERO));
        var up = new Vec3(0, .1, 0);
        assertEquals(up, TriangleMovement.resolve(null, List.of(), tops, old, up, List.of(), true, .6).displacement());
        var ceiling = Shapes.create(new AABB(1, old.maxY + .001, -.5, 2, old.maxY + 1, .5));
        assertEquals(Vec3.ZERO, TriangleMovement.resolve(null, List.of(), tops, old, up,
                List.of(ceiling), true, .6).displacement());
    }

    private static AABB body(double x, double y) {
        return new AABB(x - .3, y, -.3, x + .3, y + 1.8, .3);
    }
}
