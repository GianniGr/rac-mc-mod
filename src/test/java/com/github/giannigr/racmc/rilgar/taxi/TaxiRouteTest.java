package com.github.giannigr.racmc.rilgar.taxi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.util.Mth;
import org.junit.jupiter.api.Test;

final class TaxiRouteTest {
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
