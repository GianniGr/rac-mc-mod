package com.github.giannigr.racmc.presentation.client.visibomb;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VisibombMouseInputTest {
    @Test void processedFramesAccumulateAtNativeScaleAndKeepTheirSigns() {
        var input = new VisibombMouseInput();
        input.add(4, -4);
        input.add(6, -6);
        assertEquals(new VisibombMouseInput.Sample(24, -24), input.drain());
        assertEquals(new VisibombMouseInput.Sample(0, 0), input.drain());
        input.add(-10, 10);
        assertEquals(new VisibombMouseInput.Sample(-24, 24), input.drain());
    }

    @Test void smallMotionAccumulatesButSaturatedMotionDoesNotCarryOver() {
        var input = new VisibombMouseInput();
        input.add(.1, -.1);
        assertEquals(new VisibombMouseInput.Sample(0, 0), input.drain());
        input.add(.2, -.2);
        assertEquals(new VisibombMouseInput.Sample(1, -1), input.drain());
        input.add(200, -200);
        assertEquals(new VisibombMouseInput.Sample(120, -120), input.drain());
        input.add(Double.NaN, Double.POSITIVE_INFINITY);
        assertEquals(new VisibombMouseInput.Sample(0, 0), input.drain());
        input.add(-200, 200);
        assertEquals(new VisibombMouseInput.Sample(-120, 120), input.drain());
        assertEquals(new VisibombMouseInput.Sample(0, 0), new VisibombMouseInput().drain());
    }
}
