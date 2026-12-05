package com.github.giannigr.racmc.presentation.collision;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Frame;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Phase;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class Rac1LedgePlaybackTest {
    private static final Vec3 LEDGE = new Vec3(4, 70, 8);
    private static final Vec3 AFTER_OTHER_TRAVEL = LEDGE.add(0, .35, 0);
    private static final UUID ACTOR = new UUID(0, 1);
    private static final ResourceLocation KERWAN = ResourceLocation.parse("racmc:kerwan");
    private static final NovalisCollisionIdentity GEOMETRY = new NovalisCollisionIdentity(2, "a".repeat(64));

    @Test
    void firstHoldCanApplyAfterTheWallTerminalEvenWithNoClientTickBetweenFrames() {
        var playback = new Rac1LedgePlayback();
        assertTrue(playback.receive(frame(7, 10, Phase.IDLE, LEDGE), -1, false));
        var firstHold = frame(7, 12, Phase.HOLD, LEDGE);
        var oldArbitration = new Rac1LedgePlayback();
        assertTrue(oldArbitration.receive(frame(7, 10, Phase.IDLE, LEDGE), -1, false));
        // A terminal reconciliation used to count as wall ownership.
        assertTrue(oldArbitration.receive(firstHold, 4, true));
        oldArbitration.arbitrate(false);
        assertNull(oldArbitration.endpoint(LEDGE), "Without a newer frame, no HOLD can apply");
        // The last active wall frame was 11. A terminal reconciliation in the current client
        // tick is not continuing travel, and a delayed active frame 11 cannot veto tick 12.
        assertFalse(Rac1LedgePlayback.wallBlocks(firstHold, -1));
        assertFalse(Rac1LedgePlayback.wallBlocks(firstHold, 11));
        assertTrue(Rac1LedgePlayback.wallBlocks(firstHold, 12));
        assertTrue(playback.receive(firstHold, 4, Rac1LedgePlayback.wallBlocks(firstHold, 11)));
        assertEquals(-1, playback.appliedHoldTick());
        assertSame(firstHold, playback.endpoint(LEDGE));
        playback.applied(firstHold);
        assertEquals(12, playback.appliedHoldTick());
    }

    @Test
    void rejectedBlockedFramesCannotRetireThePendingHold() {
        var playback = new Rac1LedgePlayback();
        var idle = frame(7, 10, Phase.IDLE, LEDGE);
        var pendingHold = frame(7, 12, Phase.HOLD, LEDGE);
        long activeWallTick = 11;
        assertTrue(playback.receive(idle, -1, Rac1LedgePlayback.wallBlocks(idle, activeWallTick)));
        assertTrue(playback.receive(pendingHold, 4, Rac1LedgePlayback.wallBlocks(pendingHold, activeWallTick)));
        assertEquals(-1, playback.appliedHoldTick());

        assertTrue(Rac1LedgePlayback.wallBlocks(idle, activeWallTick));
        assertFalse(playback.receive(idle, 4, Rac1LedgePlayback.wallBlocks(idle, activeWallTick)));
        assertSame(pendingHold, playback.endpoint(LEDGE), "A stale IDLE must not retire an accepted HOLD");
        assertFalse(playback.receive(pendingHold, 4, true), "A duplicate HOLD is rejected even when incompatible");
        assertFalse(playback.receive(frame(7, 11, Phase.HOLD, LEDGE), 4, true));
        assertFalse(playback.receive(frame(7, 13, Phase.HOLD, LEDGE), 3, true), "Future acknowledgement");
        assertFalse(playback.receive(frame(8, 14, Phase.HOLD, LEDGE), 4, true), "Missing new-epoch handshake");
        assertSame(pendingHold, playback.endpoint(LEDGE));
        playback.applied(pendingHold);
        assertEquals(12, playback.appliedHoldTick());
    }

    @Test
    void newerIncompatibleFramesAreAcceptedButRetirePlayback() {
        var playback = holding();
        var idle = new Frame(1, ACTOR, KERWAN, GEOMETRY, 7, 12, 4, Phase.IDLE, LEDGE, false);
        assertTrue(playback.receive(idle, 4, true));
        assertSame(idle, playback.current());
        assertEquals(-1, playback.appliedHoldTick());
        assertFalse(playback.usable());

        var blockedHold = frame(7, 13, Phase.HOLD, LEDGE);
        assertTrue(playback.receive(blockedHold, 4, true));
        assertSame(blockedHold, playback.current());
        playback.arbitrate(false);
        assertNull(playback.endpoint(LEDGE), "A previously blocked endpoint cannot become usable on its own");
        var next = frame(7, 14, Phase.HOLD, LEDGE);
        assertTrue(playback.receive(next, 4, false));
        assertSame(next, playback.endpoint(LEDGE));
    }

    @Test
    void wallYieldCannotReplayAnAppliedHoldAndANewerSameEpochFrameCanResume() {
        var playback = holding();
        assertEquals(11, playback.appliedHoldTick());
        playback.arbitrate(true); // Wall travel replaces the ledge.
        assertNull(playback.endpoint(AFTER_OTHER_TRAVEL));
        assertFalse(playback.holding());
        assertEquals(-1, playback.appliedHoldTick());
        playback.arbitrate(false);
        assertFalse(playback.receive(frame(7, 11, Phase.HOLD, LEDGE), 4, false));
        assertNull(playback.endpoint(AFTER_OTHER_TRAVEL));
        var newer = frame(7, 12, Phase.HOLD, AFTER_OTHER_TRAVEL);
        assertTrue(playback.receive(newer, 4, false));
        assertSame(newer, playback.endpoint(AFTER_OTHER_TRAVEL));
    }

    @Test
    void cableYieldRetiresFramesReceivedWhileItControlsEvenAcrossAnEpochChange() {
        var playback = holding();
        playback.arbitrate(true); // Cable takes over between ledge frames.
        assertTrue(playback.receive(frame(7, 12, Phase.HOLD, LEDGE), 4, true));
        assertTrue(playback.receive(frame(8, 13, Phase.IDLE, LEDGE), 4, true));
        assertTrue(playback.receive(frame(8, 14, Phase.HOLD, LEDGE), 4, true));
        assertNull(playback.endpoint(LEDGE));
        playback.arbitrate(false);
        assertNull(playback.endpoint(AFTER_OTHER_TRAVEL));
        assertFalse(playback.receive(frame(7, 15, Phase.IDLE, LEDGE), 4, false));
        assertFalse(playback.receive(new Frame(2, ACTOR, KERWAN, GEOMETRY, 8, 15, 4, Phase.HOLD, LEDGE, false), 4, false));
        assertFalse(playback.receive(new Frame(1, ACTOR, KERWAN, new NovalisCollisionIdentity(2, "b".repeat(64)),
                8, 15, 4, Phase.HOLD, LEDGE, false), 4, false));
        var renewed = frame(8, 15, Phase.HOLD, AFTER_OTHER_TRAVEL);
        assertTrue(playback.receive(renewed, 4, false));
        assertSame(renewed, playback.endpoint(AFTER_OTHER_TRAVEL));
    }

    @Test
    void terminalFrameAppliesOnceAfterAUsableHoldAndOrdinaryTravelDoesNotRearmIt() {
        var playback = holding();
        var terminal = frame(7, 12, Phase.RELEASE, LEDGE.add(0, 1, 0));
        assertTrue(playback.receive(terminal, 4, false));
        assertSame(terminal, playback.endpoint(LEDGE));
        playback.applied(terminal);
        assertEquals(-1, playback.appliedHoldTick(), "Released endpoints cannot authorize lateral input");
        assertNull(playback.endpoint(terminal.feet()));
        assertNull(playback.endpoint(AFTER_OTHER_TRAVEL));
        assertTrue(playback.receive(new Frame(1, ACTOR, KERWAN, GEOMETRY,
                7, 13, 4, Phase.IDLE, terminal.feet(), true), 4, false));
        assertNull(playback.endpoint(terminal.feet()));

        var yielded = holding();
        yielded.arbitrate(true);
        yielded.arbitrate(false);
        assertTrue(yielded.receive(terminal, 4, false));
        assertNull(yielded.endpoint(AFTER_OTHER_TRAVEL), "No terminal pin after another owner moved the actor");
    }

    @Test
    void independentMovementRetiresTheOldHoldEvenIfThePlayerReturnsToItsFeet() {
        var playback = holding();
        assertNotNull(playback.endpoint(LEDGE), "Repeating a stationary hold is normal");
        assertNull(playback.endpoint(AFTER_OTHER_TRAVEL));
        assertNull(playback.endpoint(LEDGE));
    }

    private static Rac1LedgePlayback holding() {
        var playback = new Rac1LedgePlayback();
        assertTrue(playback.receive(frame(7, 10, Phase.IDLE, LEDGE), -1, false));
        var hold = frame(7, 11, Phase.HOLD, LEDGE);
        assertTrue(playback.receive(hold, 4, false));
        assertSame(hold, playback.endpoint(LEDGE));
        playback.applied(hold);
        return playback;
    }

    private static Frame frame(long epoch, long tick, Phase phase, Vec3 feet) {
        return new Frame(1, ACTOR, KERWAN, GEOMETRY, epoch, tick, phase == Phase.IDLE ? -1 : 4, phase, feet, phase == Phase.RELEASE);
    }
}
