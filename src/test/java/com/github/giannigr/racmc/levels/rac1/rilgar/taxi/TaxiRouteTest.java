package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Pose;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Stop;
import net.minecraft.util.Mth;
import org.junit.jupiter.api.Test;

final class TaxiRouteTest {
    @Test
    void standingRouteUsesTheSeatedCadenceAndSamplesBetweenExactDocks() {
        for (var seated : new TaxiRoute[]{TaxiRoute.OUTBOUND, TaxiRoute.RETURN}) {
            var start = seated.pose(0);
            var end = seated.pose(seated.length);
            var from = new Stop(2, new Pose(start.pivot().add(.0001, 0, 0), start.yaw()));
            var to = new Stop(4, new Pose(end.pivot().add(0, .0003, 0), end.yaw()));
            var standing = RilgarStandingRoute.rail(seated, from, to);
            assertEquals(from.pose(), standing.ticks().getFirst().from());
            assertEquals(to.pose(), standing.ticks().getLast().to());
            double distance = 0;
            for (var tick : standing.ticks()) {
                double next = seated.advance(distance);
                assertEquals(TaxiRoute.SWEEP_STEPS, tick.segments().size());
                for (int step = 1; step <= TaxiRoute.SWEEP_STEPS; step++) {
                    var target = seated.pose(TaxiRoute.sweepDistance(distance, next, step));
                    var expected = next == seated.length && step == TaxiRoute.SWEEP_STEPS
                            ? to.pose() : new Pose(target.pivot(), target.yaw());
                    assertEquals(expected, tick.segments().get(step - 1).to());
                }
                distance = next;
            }
            assertEquals(seated.length, distance);
        }
    }

    @Test
    void directedRoutesKeepTheirDifferentLandmarksAndExactParkedPoses() {
        var outbound = TaxiRoute.OUTBOUND;
        var back = TaxiRoute.RETURN;
        assertTrue(outbound.length > 90 && outbound.length < 110);
        assertTrue(back.length > 200 && back.length < 250);
        assertTrue(outbound.pose(outbound.length * .50).pivot().x < 32);
        assertTrue(back.pose(back.length * .22).pivot().x > 72);
        assertTrue(back.pose(back.length * .78).pivot().z > 151);
        for (var route : new TaxiRoute[]{outbound, back}) {
            assertEquals(route.source.dock, route.pose(0).pivot());
            assertEquals(route.source.yaw, route.pose(0).yaw(), .001);
            assertEquals(route.source.other().dock, route.pose(route.length).pivot());
            assertEquals(route.source.other().yaw, route.pose(route.length).yaw(), .001);
            assertTrue(route.advance(0) < TaxiRoute.SPEED / 2);
            assertTrue(route.advance(route.length - 1) - (route.length - 1) < TaxiRoute.SPEED);
            for (double d = 0; d < route.length; d = route.advance(d)) {
                var next = route.pose(route.advance(d));
                assertTrue(route.pose(d).pivot().distanceTo(next.pivot()) <= TaxiRoute.SPEED + 1E-6);
                assertTrue(Math.abs(Mth.wrapDegrees(next.yaw() - route.pose(d).yaw())) < 40,
                        "Abrupt steering on " + route.source + " at " + d);
            }
        }
    }
}
