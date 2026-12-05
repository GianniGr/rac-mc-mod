package com.github.giannigr.racmc.presentation.level;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class NovalisLevelWaterMotionTest {
    @Test
    void usesBothOriginalHeightsAndKeepsThe64StepBobPeriod() {
        assertEquals(0.5, NovalisLevelWaterMotion.bobWeight(0), 1e-12);
        assertEquals(0, NovalisLevelWaterMotion.bobWeight(16), 1e-12);
        assertEquals(1, NovalisLevelWaterMotion.bobWeight(48), 1e-12);
        assertEquals(0, NovalisLevelWaterMotion.bobWeight(80), 1e-12);
        assertEquals(42.25, NovalisLevelWaterMotion.height(43, 42, .25));
    }

    @Test
    void scrollAndWobbleWrapWithoutChangingDirectionOrGroup() {
        assertEquals(-.25, NovalisLevelWaterMotion.scroll(.25f, -.5f, 10));
        assertEquals(.25, NovalisLevelWaterMotion.scroll(.25f, .5f, 10));
        assertEquals(-Math.PI, NovalisLevelWaterMotion.wobbleAngle(0, 1, 0), 1e-12);
        assertEquals(0, NovalisLevelWaterMotion.wobbleAngle(4, 1, 0), 1e-12);
        int group = NovalisLevelWaterMotion.wobbleGroup(1.0f, 2.0f);
        assertEquals(0, group);
        assertEquals(NovalisLevelWaterMotion.wobbleAngle(group, 1, 7.5),
                NovalisLevelWaterMotion.wobbleAngle(group, 1, 519.5), 1e-12);
    }
}
