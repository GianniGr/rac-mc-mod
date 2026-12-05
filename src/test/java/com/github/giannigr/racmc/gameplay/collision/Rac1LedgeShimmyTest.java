package com.github.giannigr.racmc.gameplay.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeHang.Controls;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class Rac1LedgeShimmyTest {
    private static final Vec3 OUT = new Vec3(-1, 0, 0);
    private static final Controls LEFT = new Controls(false, false, false, false, true, false);
    private static final Controls RIGHT = new Controls(false, false, false, false, false, true);
    private static final Controls FORWARD_LEFT = new Controls(false, false, false, true, true, false);
    private static final Controls BOTH = new Controls(false, false, false, false, true, true);

    @Test
    void gripDeterminesTheSideAndChangingDirectionRestartsTheStep() {
        var shimmy = new Rac1LedgeShimmy();
        assertEquals(-1, shimmy.direction(LEFT, OUT).z);
        assertEquals(-1, shimmy.direction(FORWARD_LEFT, OUT).z);
        for (int step = 0; step < 3; step++) shimmy.displacement(Vec3.ZERO, new Vec3(0, 0, -.3), 1);
        assertEquals(1, shimmy.direction(RIGHT, OUT).z);
        assertEquals(0, shimmy.displacement(Vec3.ZERO, new Vec3(0, 0, .3), 1).lengthSqr());
        assertEquals(Vec3.ZERO, shimmy.direction(BOTH, OUT));
        assertEquals(-1, shimmy.direction(LEFT, new Vec3(0, 0, 1)).x);
    }

    @Test
    void midpointMotionUsesTheSignedHalfRateWithoutConsumingTheLookaheadAsDisplacement() {
        var shimmy = new Rac1LedgeShimmy();
        var beside = new Vec3(0, 6, .30);
        shimmy.direction(RIGHT, OUT);
        double peak = 0;
        boolean reversed = false;
        int stopped = 0;
        for (int step = 0; step < 24; step++) {
            assertEquals(step, shimmy.key());
            var delta = shimmy.displacement(Vec3.ZERO, beside, 1);
            assertEquals(0, delta.y, 1e-10);
            peak = Math.max(peak, delta.length());
            reversed |= delta.z < 0;
            assertEquals(0x25, shimmy.sequence(), "Signed recoil stays in the same slot");
            if (delta.lengthSqr() == 0) stopped++;
        }
        assertEquals(.081, peak, 1e-10);
        assertTrue(reversed && stopped > 0);
        shimmy.end();
        shimmy.direction(LEFT, OUT);
        assertEquals(0x24, shimmy.sequence());
        assertEquals(0, shimmy.key());
        assertEquals(0, shimmy.displacement(Vec3.ZERO, beside, 1).lengthSqr());
    }
}
