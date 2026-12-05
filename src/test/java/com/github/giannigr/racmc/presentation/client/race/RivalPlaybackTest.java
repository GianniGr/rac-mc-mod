package com.github.giannigr.racmc.presentation.client.race;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.race.RaceScene;
import java.util.List;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class RivalPlaybackTest {
    private static final UUID RACE = new UUID(0, 1);
    private static final ResourceLocation WORLD = ResourceLocation.withDefaultNamespace("overworld");

    @Test void packetArrivalDoesNotChangeTheRenderIntervalAndPartialRolloverDoesNotReverseIt() {
        var playback = new RivalPlayback();
        playback.accept(frame(1, 0, rival(0)));
        playback.tick();
        playback.accept(frame(2, 1, rival(1)));
        playback.tick();
        assertEquals(.5, x(playback, .5f));
        playback.accept(frame(3, 2, rival(2)));
        assertEquals(.5, x(playback, .5f));
        assertEquals(.5, x(playback, .25f));
        assertEquals(1, x(playback, 1));
        playback.tick();
        assertEquals(1, x(playback, 0));
        assertEquals(2, x(playback, 1));
    }

    @Test void stallsHoldAndBurstsCatchUpThroughIntermediateSamplesAtABoundedRate() {
        var playback = new RivalPlayback();
        playback.accept(frame(1, 0, rival(0)));
        playback.tick();
        playback.accept(frame(2, 1, rival(1)));
        playback.tick();
        for (int i = 0; i < 4; i++) {
            playback.tick();
            assertEquals(1, x(playback, .75f));
        }
        for (int tick = 2; tick <= 5; tick++) playback.accept(frame(tick + 1, tick, rival(tick)));
        playback.tick();
        assertEquals(1, x(playback, 0));
        assertEquals(2.25, x(playback, 1));
        playback.tick();
        assertEquals(2.25, x(playback, 0));
        assertEquals(3.5, x(playback, 1));
    }

    @Test void boundedOmissionsInterpolateAndLongGapsReanchorOnlyAtATickBoundary() {
        var playback = new RivalPlayback();
        playback.accept(frame(1, 0, rival(0)));
        playback.tick();
        playback.accept(frame(2, 4, rival(4)));
        playback.tick();
        assertEquals(1.25, x(playback, 1));
        playback.accept(frame(3, 20, rival(20)));
        assertEquals(1.25, x(playback, 1));
        playback.tick();
        assertEquals(20, x(playback, 0));
        assertEquals(20, x(playback, 1));
    }

    @Test void visibilityAndSequenceAreImmediateEvenWhenPlaybackIsBehind() {
        var playback = new RivalPlayback();
        var human = new RaceScene.Racer(0, 99, Vec3.ZERO, 0);
        playback.accept(frame(1, 10, human, rival(10)));
        playback.accept(frame(3, 11, human)); // Finished or individually untracked.
        assertFalse(playback.hasRivals());
        assertNull(playback.pose(playback.sample(0), 1));
        playback.accept(frame(2, 12, rival(99)));
        assertFalse(playback.hasRivals());
        playback.accept(frame(4, 12, human, rival(20)));
        assertEquals(20, x(playback, 0)); // Never interpolate from position 10.
        playback.tick();
        assertEquals(20, x(playback, 1));
        playback.accept(frame(5, 12)); // Same-tick empty scene still clears on untrack.
        assertNull(playback.sample(0));
        playback.accept(frame(4, 13, rival(99)));
        assertFalse(playback.hasRivals());
        playback.accept(frame(6, 13, rival(30)));
        assertEquals(30, x(playback, 0));
    }

    @Test void timeoutKeepsSequenceGuardAndRaceOrWorldChangeRestartsTheClock() {
        var playback = new RivalPlayback();
        playback.accept(frame(3, 10, rival(1)));
        for (int i = 0; i < 20; i++) playback.tick();
        assertEquals(1, x(playback, .99f));
        playback.tick();
        assertNull(playback.sample(0));
        playback.accept(frame(2, 11, rival(2)));
        assertFalse(playback.hasRivals());
        playback.accept(frame(4, 50, rival(3)));
        playback.accept(new RaceScene(WORLD, new UUID(0, 2), 5, 5, 0, List.of(rival(4))));
        assertEquals(4, x(playback, 0));
        playback.reset(); // World or recipient instance changes.
        playback.accept(frame(1, 1, rival(5)));
        assertTrue(playback.hasRivals());
        assertEquals(5, x(playback, 1));
    }

    @Test void yawUsesAdjacentRawAnglesAndDoesNotCarryHistoryAcrossMissingSamples() {
        var playback = new RivalPlayback();
        playback.accept(frame(1, 0, rival(0, 170)));
        playback.accept(frame(2, 1, rival(1, -150)));
        playback.tick();
        assertEquals(-164, Mth.wrapDegrees(playback.pose(playback.sample(1), 1).yaw()));
        playback.accept(frame(3, 2, rival(2, -150)));
        playback.tick();
        assertEquals(-150, Mth.wrapDegrees(playback.pose(playback.sample(1), 1).yaw()));
        playback.accept(frame(4, 4, rival(4, 70)));
        playback.tick();
        playback.tick();
        assertEquals(70, Mth.wrapDegrees(playback.pose(playback.sample(1), 1).yaw()));
        assertEquals(4, x(playback, 1));
    }

    private static RaceScene frame(long serial, int tick, RaceScene.Racer... racers) {
        return new RaceScene(WORLD, RACE, serial, tick, tick, List.of(racers));
    }

    private static RaceScene.Racer rival(double x) {
        return rival(x, 0);
    }

    private static RaceScene.Racer rival(double x, float yaw) {
        return new RaceScene.Racer(1, 0, new Vec3(x, 0, 0), yaw);
    }

    private static double x(RivalPlayback playback, float partial) {
        return playback.pose(playback.sample(partial), 1).feet().x;
    }
}
