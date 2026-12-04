package com.github.giannigr.racmc.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.collision.Rac1LedgeHang.Controls;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class Rac1LedgeShimmyTest {
    private static final Vec3 OUT = new Vec3(-1, 0, 0);
    private static final Controls LEFT = new Controls(false, false, false, false, true, false);
    private static final Controls RIGHT = new Controls(false, false, false, false, false, true);
    private static final Controls FORWARD_LEFT = new Controls(false, false, false, true, true, false);
    private static final Controls BOTH = new Controls(false, false, false, false, true, true);

    @Test
    void cameraYawConvertsTheStickButTheGripDeterminesTheSide() {
        var shimmy = new Rac1LedgeShimmy();
        assertEquals(-1, shimmy.direction(LEFT, -90, OUT).z);
        assertEquals(Vec3.ZERO, shimmy.direction(LEFT, 90, OUT), "Reverse must pass back through stationary hang");
        assertEquals(1, shimmy.direction(LEFT, 90, OUT).z);
        assertEquals(Vec3.ZERO, shimmy.direction(BOTH, 90, OUT));
        assertEquals(1, shimmy.direction(RIGHT, -90, OUT).z);
    }

    @Test
    void entryIsStrictAtFortyFiveDegreesAndContinuationIncludesTheBoundary() {
        var shimmy = new Rac1LedgeShimmy();
        assertEquals(Vec3.ZERO, shimmy.direction(FORWARD_LEFT, -90, OUT));
        assertEquals(-1, shimmy.direction(LEFT, -90, OUT).z);
        assertEquals(-1, shimmy.direction(FORWARD_LEFT, -90, OUT).z);
        assertEquals(Vec3.ZERO, shimmy.direction(BOTH, -90, OUT));
        assertEquals(Vec3.ZERO, shimmy.direction(FORWARD_LEFT, -90, OUT));
    }

    @Test
    void midpointMotionUsesTheSignedHalfRateWithoutConsumingTheLookaheadAsDisplacement() {
        var shimmy = new Rac1LedgeShimmy();
        var beside = new Vec3(0, 6, .30);
        shimmy.direction(RIGHT, -90, OUT);
        double peak = 0;
        boolean reversed = false;
        int stopped = 0;
        for (int step = 0; step < 24; step++) {
            var delta = shimmy.displacement(Vec3.ZERO, beside, 1);
            assertEquals(0, delta.y, 1e-10);
            peak = Math.max(peak, delta.length());
            reversed |= delta.z < 0;
            if (delta.lengthSqr() == 0) stopped++;
        }
        assertEquals(.081, peak, 1e-10);
        assertTrue(reversed && stopped > 0);
        shimmy.end();
        assertEquals(0, shimmy.displacement(Vec3.ZERO, beside, 1).lengthSqr());
    }
}
