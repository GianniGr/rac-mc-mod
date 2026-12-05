package com.github.giannigr.racmc.levels.rac1.rilgar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarTrackGeometry.Patch;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.Test;

class RilgarTrackGeometryTest {
    @Test
    void placesTheVerifiedStartAndFinishInOneWorldFrame() {
        assertEquals(new Vec3(0.5, 65, 0.5), RilgarCourseTransform.sourceToWorld(247, 287, 76));
        var finish = RilgarCourseTransform.sourceToWorld(240.040268, 274.405273, 75.684517);
        assertEquals(-4.719799, finish.x, 1.0E-6);
        assertEquals(64.76338775, finish.y, 1.0E-6);
        assertEquals(9.94604525, finish.z, 1.0E-6);
        assertEquals(30.321, RilgarCourseTransform.sourceToWorldYaw(-2.1), 0.001);
    }

    @Test
    void closesTheSupportedMainLapInGateOrder() {
        var gates = RilgarRaceCourse.gates();
        var legs = RilgarRaceCourse.rankLegs();
        assertEquals(gates.size(), legs.size());
        var prior = gates.getLast().center();
        for (int i = 0; i < gates.size(); i++) {
            var leg = legs.get(i);
            assertEquals(prior, leg.getFirst());
            assertEquals(gates.get(i).center(), leg.getLast());
            assertTrue(gates.get(i).forward().dot(leg.getLast().subtract(leg.get(leg.size() - 2))) > 0);
            for (int j = 1; j < leg.size(); j++) {
                var start = leg.get(j - 1);
                var end = leg.get(j);
                int steps = (int) Math.ceil(start.distanceTo(end) / .75);
                for (int k = 0; k <= steps; k++) {
                    var point = start.lerp(end, k / (double) steps);
                    double surface = top(RilgarTrackLayout.GEOMETRY, point.x, point.z, point.y + .6, point.y - .6);
                    assertTrue(surface > point.y - .5999, () -> "Unsupported main lap at " + point);
                }
            }
            prior = leg.getLast();
        }
    }

    @Test
    void bankAndRampKeepTheirOwnEdgesAcrossChunkAndBlockSeams() {
        var geometry = new RilgarTrackGeometry(List.of(
                Patch.deck(new Vec3(-2, 64, 15), new Vec3(2, 65, 15), new Vec3(2, 66, 17), 0.25),
                Patch.deck(new Vec3(-2, 64, 15), new Vec3(2, 66, 17), new Vec3(-2, 65, 17), 0.25)));

        assertEquals(64.125, top(geometry, -1.875, 15.125, 68, 63));
        assertEquals(65.000, top(geometry, 1.875, 15.125, 68, 63));
        assertEquals(65.125, top(geometry, 0.125, 16.125, 68, 63));
        assertEquals(65.000, top(geometry, -0.125, 16.125, 68, 63));
        assertEquals(63, top(geometry, -2.125, 16.125, 68, 63));
        assertEquals(63, top(geometry, 2.125, 16.125, 68, 63));
    }

    @Test
    void distinctDecksAtTheSameCoordinatesLeaveAnOpenTunnelAndAGap() {
        var patches = new ArrayList<Patch>();
        deck(patches, 0, 3, 64);
        deck(patches, 0, 3, 68);
        deck(patches, 4, 7, 64.125);
        var geometry = new RilgarTrackGeometry(patches);

        assertEquals(68, top(geometry, 1.125, 1.125, 70, 63));
        assertEquals(64, top(geometry, 1.125, 1.125, 66, 63));
        assertTrue(geometry.shape(new BlockPos(1, 66, 1)).isEmpty());
        assertEquals(63, top(geometry, 3.125, 1.125, 70, 63));
        assertEquals(64.125, top(geometry, 4.125, 1.125, 70, 63));
    }

    private static void deck(List<Patch> patches, double startX, double endX, double y) {
        var a = new Vec3(startX, y, 0);
        var b = new Vec3(startX, y, 2);
        var c = new Vec3(endX, y, 2);
        var d = new Vec3(endX, y, 0);
        patches.add(Patch.deck(a, b, c, 0.25));
        patches.add(Patch.deck(a, c, d, 0.25));
    }

    private static double top(RilgarTrackGeometry geometry, double x, double z, double fromY, double toY) {
        var falling = new AABB(x - 0.01, fromY, z - 0.01, x + 0.01, fromY + 1, z + 0.01);
        var shapes = new ArrayList<VoxelShape>();
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(x, toY, z), BlockPos.containing(x, fromY, z))) {
            shapes.add(geometry.shape(pos).move(pos.getX(), pos.getY(), pos.getZ()));
        }
        return fromY + Shapes.collide(Direction.Axis.Y, falling, shapes, toY - fromY);
    }
}
