package com.github.giannigr.racmc.presentation.client.crank;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.crank.CrankSnapshot;
import com.github.giannigr.racmc.gameplay.crank.CrankSnapshot.Phase;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisCranks;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class CrankFramesTest {
    private static final ResourceLocation NOVALIS = NovalisLevel.LEVEL.location();
    private static final UUID RUN = UUID.randomUUID();
    private static final UUID ACTOR = UUID.randomUUID();

    @Test
    void acceptOnlyExactRunAndInstallationAndResetForAnotherLevelInstance() {
        var frames = new CrankFrames();
        var start = frame(RUN, 296, 1, 15, Phase.READY, 0, 0);
        assertNull(frames.accept(start, ResourceLocation.withDefaultNamespace("overworld"), 15));
        assertNull(frames.accept(frame(RUN, 672, 1, 15, Phase.READY, 0, 0), NOVALIS, 15));
        assertNotNull(frames.accept(start, NOVALIS, 15));
        assertNull(frames.accept(start, NOVALIS, 16));
        var otherRun = frame(UUID.randomUUID(), 296, 3, 17, Phase.HOLD, 0, 0);
        assertNull(frames.accept(otherRun, NOVALIS, 17));
        assertNotNull(frames.accept(frame(RUN, 297, 1, 16, Phase.READY, 0, 0), NOVALIS, 17));
        frames.clear();
        assertNull(frames.get(NovalisCranks.id(297)));
        assertNotNull(frames.accept(otherRun, NOVALIS, 18));
    }

    @Test
    void lateOrRenewedTrackingSnapsWithoutAudioAndKnownMovementInterpolatesOnlyOnce() {
        var frames = new CrankFrames();
        var first = frames.accept(frame(RUN, 296, 2, 20, Phase.TURN, .2, .4), NOVALIS, 20);
        assertEquals(.4, first.progress(0, 20));
        assertEquals(CrankAudioPlan.QUIET, first.cues());
        var step = frames.accept(frame(RUN, 296, 3, 21, Phase.TURN, .4, .6), NOVALIS, 21);
        assertTrue(step.sameOperator());
        assertEquals(.5, step.progress(.5f, 21));
        assertEquals(.6, step.progress(0, 22));
        var heartbeat = frames.accept(frame(RUN, 296, 3, 25, Phase.TURN, .4, .6), NOVALIS, 25);
        assertEquals(.6, heartbeat.progress(0, 25));
        assertEquals(CrankAudioPlan.QUIET, heartbeat.cues());
        var ending = frames.accept(frame(RUN, 296, 4, 43, Phase.COMPLETE, .9, 1), NOVALIS, 43);
        assertEquals(1, ending.progress(0, 43));
        assertEquals(CrankAudioPlan.QUIET, ending.cues());
        assertEquals(.375, ending.sink(ending.frame().phaseTick()));
    }

    @Test
    void onlyALiveCompletionCanPlayItsSinkAndCompletionCue() {
        var frames = new CrankFrames();
        assertNotNull(frames.accept(frame(RUN, 296, 3, 39, Phase.TURN, .7, .9), NOVALIS, 39));
        var done = frames.accept(frame(RUN, 296, 4, 40, Phase.COMPLETE, .9, 1), NOVALIS, 40);
        assertTrue(done.cues().complete());
        assertEquals(0, done.sink(done.frame().phaseTick()));
        assertEquals(.1875, done.sink(done.frame().phaseTick() + 10));
        assertEquals(.375, done.sink(done.frame().phaseTick() + 20));
        var heart = frames.accept(frame(RUN, 296, 4, 41, Phase.COMPLETE, .9, 1), NOVALIS, 41);
        assertEquals(CrankAudioPlan.QUIET, heart.cues());
        assertEquals(.1875, heart.sink(heart.frame().phaseTick() + 10));
    }

    @Test
    void detachStopsTheOperatorAndDoesNotResurrectOnOldFrames() {
        var frames = new CrankFrames();
        var latched = frame(RUN, 297, 1, 19, Phase.LATCH, 0, 0);
        assertNotNull(frames.accept(latched, NOVALIS, 19));
        var moved = frames.accept(frame(RUN, 297, 2, 39, Phase.TURN, 0, .1), NOVALIS, 39);
        assertNotNull(moved);
        var released = frames.accept(frame(RUN, 297, 3, 40, Phase.ROLLBACK, .1, .1), NOVALIS, 40);
        assertNotNull(released.prior().actor());
        assertFalse(released.frame().phase().operating());
        assertNull(released.frame().actor());
        assertNull(frames.accept(latched, NOVALIS, 41));
        assertNull(frames.accept(frame(RUN, 297, 4, 41, Phase.ROLLBACK, .1, Double.NaN), NOVALIS, 41));
    }

    @Test
    void expiredLocalLatchKeepsItsAcceptedPoseButCannotRenewControl() {
        var frames = new CrankFrames();
        var first = frame(RUN, 296, 1, 21, Phase.TURN, .2, .4);
        assertTrue(frames.accept(first, NOVALIS, 21).controlsLocal());
        var delayed = frame(RUN, 296, 1, 22, Phase.TURN, .2, .4);
        var renewed = frames.accept(delayed, NOVALIS, 34);
        assertSame(delayed, frames.get(delayed.placement()).frame());
        assertEquals(.4, renewed.progress(0, 34));
        assertEquals(CrankAudioPlan.QUIET, renewed.cues());
        assertFalse(renewed.controlsLocal());
        assertFalse(frames.accept(frame(RUN, 296, 2, 23, Phase.HOLD, .4, .4), NOVALIS, 35).controlsLocal());

        var newLatch = new CrankSnapshot(NOVALIS, first.placement(), RUN, 3, 44, 44, 44,
                Phase.LATCH, .4, .4, ACTOR, 7, first.feet(), 0, 0, 0, 0, 0);
        assertTrue(frames.accept(newLatch, NOVALIS, 44).controlsLocal());
        frames.clear();
        assertTrue(frames.accept(first, NOVALIS, 45).controlsLocal());
    }

    private static CrankSnapshot frame(UUID run, int placement, long change, long tick,
            Phase phase, double before, double progress) {
        boolean held = phase.operating();
        return new CrankSnapshot(NOVALIS, NovalisCranks.id(placement), run, change, tick, 15,
                held ? 15 : 0, phase, before, progress, held ? ACTOR : null, held ? 7 : -1,
                new Vec3(8, 67, 33), 0, 0, held && phase == Phase.TURN ? 2 : 0, 0, 0);
    }
}
