package com.github.giannigr.racmc.presentation.client.visibomb;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class VisibombEffectsTest {
    @Test
    void reducedMotionFreezesBothStaticOffsetsAndNormalMotionResumesAtTheCurrentTick() {
        assertEquals(3, VisibombEffects.staticScroll(5, 7, false));
        assertEquals(15, VisibombEffects.staticScroll(5, 3, false));
        assertEquals(0, VisibombEffects.staticScroll(5, 7, true));
        assertEquals(0, VisibombEffects.staticScroll(5, 3, true));
        assertEquals(0, VisibombEffects.staticScroll(6, 7, true));
        assertEquals(0, VisibombEffects.staticScroll(6, 3, true));
        assertEquals(10, VisibombEffects.staticScroll(6, 7, false));
        assertEquals(2, VisibombEffects.staticScroll(6, 3, false));
    }
}
