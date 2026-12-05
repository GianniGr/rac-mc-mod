package com.github.giannigr.racmc.presentation.level;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.blaze3d.pipeline.RenderTarget;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class NovalisLevelWaterRenderTest {
    @Test
    void waterUsesBlockTranslucencyAndRestoresParticlesEvenOnFailure() {
        var calls = new ArrayList<String>();
        var blocks = new Target("blocks", calls);
        var particles = new Target("particles", calls);
        NovalisLevelWaterRender.withNativeFluidDepth(blocks, particles, () -> calls.add("water"));
        assertEquals(List.of("blocks", "water", "particles"), calls);

        calls.clear();
        var failure = new IllegalStateException("water draw failed");
        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> NovalisLevelWaterRender.withNativeFluidDepth(blocks, particles, () -> {
                    calls.add("water");
                    throw failure;
                })));
        assertEquals(List.of("blocks", "water", "particles"), calls);
    }

    @Test
    void ordinaryOrIncompleteTargetsDrawIntoTheAlreadyBoundTarget() {
        var calls = new ArrayList<String>();
        var blocks = new Target("blocks", calls);
        var particles = new Target("particles", calls);
        Runnable water = () -> calls.add("water");
        NovalisLevelWaterRender.withNativeFluidDepth(null, null, water);
        NovalisLevelWaterRender.withNativeFluidDepth(blocks, null, water);
        NovalisLevelWaterRender.withNativeFluidDepth(null, particles, water);
        assertEquals(List.of("water", "water", "water"), calls);
    }

    private static final class Target extends RenderTarget {
        private final String label;
        private final List<String> calls;

        Target(String label, List<String> calls) {
            super(true);
            this.label = label;
            this.calls = calls;
        }

        @Override public void bindWrite(boolean setViewport) {
            assertFalse(setViewport);
            calls.add(label);
        }
    }
}
