package com.github.giannigr.racmc.presentation.client.swingshot;

import java.util.UUID;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static com.github.giannigr.racmc.presentation.client.swingshot.SwingshotFrameHistory.Cue.LAUNCH;
import static com.github.giannigr.racmc.presentation.client.swingshot.SwingshotPresentationFrame.Phase.*;
import static org.junit.jupiter.api.Assertions.*;

class SwingshotFrameHistoryTest {
    private static final UUID ACTOR = new UUID(0, 1);
    private static final Vec3 ANCHOR = new Vec3(8, 4, 0);
    private final SwingshotFrameHistory history = new SwingshotFrameHistory();

    @Test void pullOrdersAndDeduplicatesAllThreeCueEdgesEvenInTheSameTick() {
        var fire = frame(3, FIRE, 10, true, false);
        var latch = frame(3, LATCH, 10, true, false);
        var pull = frame(3, PULL, 10, true, false);
        assertEquals(LAUNCH, history.accept(fire, 10, 10));
        assertEquals(SwingshotFrameHistory.Cue.LATCH, history.accept(latch, 10, 10));
        assertEquals(SwingshotFrameHistory.Cue.PULL, history.accept(pull, 10, 10));
        assertNull(history.accept(latch, 10, 10));
        assertNull(history.accept(pull, 10, 10));
        assertNull(history.accept(fire, 10, 10));
        assertEquals(10, history.track(pull).deployTick());
        assertEquals(10, history.track(pull).latchTick());
    }

    @Test void lateTrackingAndCanceledOrUnusedPhasesAreSilent() {
        var snapshot = frame(4, LATCH, 20, false, true);
        assertNull(history.accept(snapshot, 20, 20));
        assertNotNull(history.track(snapshot));
        assertNull(history.accept(frame(4, LATCH, 20, true, true), 20, 20));
        assertNull(history.accept(frame(4, SWING, 21, true, true), 21, 21));
        assertNull(history.accept(frame(4, RETRACT, 22, true, true), 22, 22));
        assertNull(history.accept(frame(4, RESET, 23, true, true), 23, 23));
        assertNull(history.track(snapshot));
        assertNull(history.accept(frame(4, SWING, 23, true, true), 23, 23));
        assertEquals(LAUNCH, history.accept(frame(5, FIRE, 24, true, false), 24, 24));
        assertNull(history.accept(frame(5, RESET, 25, false, false), 25, 25));
        assertNull(history.accept(frame(5, LATCH, 26, true, false), 26, 26));
        assertNull(history.accept(frame(5, PULL, 27, true, false), 27, 27));
        assertNull(history.accept(frame(6, FIRE, 28, true, false), 32, 32));
    }

    @Test void interpolatesOnlyConsecutiveSamplesInTheSameSession() {
        var launch = frame(8, FIRE, 30, true, false);
        var next = new SwingshotPresentationFrame(ACTOR, 8, 30, 31, FIRE, InteractionHand.MAIN_HAND, false,
                Vec3.ZERO, new Vec3(5, 0, 0), ANCHOR, false);
        assertEquals(LAUNCH, history.accept(launch, 30, 30));
        assertNull(history.accept(next, 31, 31));
        assertEquals(new Vec3(3, 0, 0), history.track(next).hook(.5f));
        var gap = frame(8, LATCH, 34, true, false);
        assertEquals(SwingshotFrameHistory.Cue.LATCH, history.accept(gap, 34, 34));
        assertEquals(ANCHOR, history.track(gap).hook(.5f));
        history.clear();
        assertNull(history.track(gap));
    }

    private static SwingshotPresentationFrame frame(long serial, SwingshotPresentationFrame.Phase phase,
                                                      long tick, boolean cue, boolean swing) {
        return new SwingshotPresentationFrame(ACTOR, serial, tick, tick, phase, InteractionHand.MAIN_HAND,
                swing, Vec3.ZERO, phase == FIRE ? new Vec3(1, 0, 0) : ANCHOR, ANCHOR, cue);
    }
}
