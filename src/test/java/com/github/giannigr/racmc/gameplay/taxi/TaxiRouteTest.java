package com.github.giannigr.racmc.gameplay.taxi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Motion;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Pose;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Rail;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Segment;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Stop;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class TaxiRouteTest {
    @Test
    void halfTurnKeepsSignedMotionAndBoundsTheIntermediateRiderArc() {
        var source = new Pose(new Vec3(3, 5, 6), 0);
        var destination = new Pose(new Vec3(5, 6, 6), 180);
        var clockwise = new Segment(source, destination, 180);
        var counterclockwise = new Segment(source, destination, -180);
        Vec3 offset = new Vec3(1, .2, 0);
        Vec3 feet = source.pivot().add(offset);
        assertTrue(source.carryTo(destination, feet)
                .distanceToSqr(destination.pivot().add(-1, .2, 0)) < 1E-12);
        assertEquals(1, clockwise.arcMargin(offset), 1E-12);
        assertEquals(1, counterclockwise.arcMargin(offset), 1E-12);
        assertEquals(180, clockwise.signedTurn());
        assertEquals(-180, counterclockwise.signedTurn());
        assertThrows(IllegalArgumentException.class, () -> new Segment(source, destination, 90));
    }

    @Test
    void railMustStartAndFinishAtItsOwnDockAndConnectEveryInterval() {
        var source = new Pose(new Vec3(3, 5, 6), 0);
        var middle = new Pose(new Vec3(5, 5, 6), 0);
        var destination = new Pose(new Vec3(9, 6, 6), 0);
        var first = new Segment(source, middle, 0);
        var second = new Segment(middle, destination, 0);
        var from = new Stop(2, source);
        var to = new Stop(4, destination);
        assertEquals(destination, new Rail(from, to, List.of(new Motion(List.of(first, second))))
                .ticks().getFirst().to());
        assertThrows(IllegalArgumentException.class, () -> new Motion(List.of(first, first)));
        assertThrows(IllegalArgumentException.class, () -> new Rail(from, to, List.of(new Motion(List.of(second)))));
        assertThrows(IllegalArgumentException.class, () -> new Rail(from, to, List.of(new Motion(List.of(first)))));
    }
}
