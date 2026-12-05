package com.github.giannigr.racmc.gameplay.movers.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Scope;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Source;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class ScopedCarryFramesTest {
    private static final Scope LIFT = new Scope(Level.OVERWORLD, Source.LIFT, 7, 42);
    // Deliberately use the same generation and watch numbers in all three mechanisms.
    private static final Scope TAXI = new Scope(Level.OVERWORLD, Source.TAXI, 7, 42);
    private static final Scope FLOAT = new Scope(Level.OVERWORLD, Source.FLOAT, 7, 42);
    private static final Vec3 STEP = new Vec3(.25, 0, 0);

    @Test
    void interleavedScopesShareOneFifoButNeverAcceptEachOthersReceipts() {
        var frames = new PlatformCarryFrames();
        long first = frames.add(LIFT, STEP);
        long taxi = frames.add(TAXI, STEP);
        long anotherLift = frames.add(LIFT, STEP);
        long floating = frames.add(FLOAT, STEP);
        assertFalse(frames.acknowledge(TAXI, taxi));
        assertFalse(frames.acknowledge(LIFT, anotherLift));
        assertTrue(frames.acknowledge(LIFT, first));
        assertFalse(frames.acknowledge(LIFT, taxi)); // Between lift's first and last issued numbers.
        assertTrue(frames.hasPending(TAXI));
        assertTrue(frames.contains(TAXI, taxi));
        assertFalse(frames.contains(LIFT, taxi));
        assertFalse(frames.canCorrect(LIFT, taxi));
        assertFalse(frames.acknowledge(FLOAT, taxi));
        frames.acknowledge(taxi); // A legacy packet has no scope and cannot claim this step.
        assertEquals(STEP.scale(3), frames.offset());
        assertTrue(frames.acknowledge(TAXI, taxi));
        assertTrue(frames.acknowledge(LIFT, anotherLift));
        assertFalse(frames.acknowledge(TAXI, floating));
        assertFalse(frames.acknowledge(new Scope(Level.OVERWORLD, Source.FLOAT, 8, 42), floating));
        assertTrue(frames.acknowledge(FLOAT, floating));
        assertFalse(frames.acknowledge(FLOAT, floating));
        assertEquals(Vec3.ZERO, frames.offset());
    }

    @Test
    void correctionIsOwnedByTheHeadAndOldReceiptsCannotCrossARebase() {
        var frames = new PlatformCarryFrames();
        long lift = frames.add(LIFT, STEP);
        long taxi = frames.add(TAXI, STEP);
        assertFalse(frames.canCorrect(TAXI, taxi));
        assertFalse(frames.canCorrect(FLOAT, lift));
        assertTrue(frames.canCorrect(LIFT, lift));
        frames.clear(); // Same operation beta invokes at the start of the vanilla rebase.
        assertFalse(frames.hasPending(TAXI));
        assertFalse(frames.contains(TAXI, taxi));
        assertEquals(taxi, frames.lastSequence());
        var freshTaxi = new Scope(Level.OVERWORLD, Source.TAXI, 7, 43);
        long fresh = frames.add(freshTaxi, STEP);
        assertTrue(fresh > taxi);
        assertFalse(frames.canCorrect(LIFT, lift));
        assertFalse(frames.acknowledge(TAXI, fresh));
        assertFalse(frames.acknowledge(freshTaxi, taxi));
        assertEquals(STEP, frames.offset());
        assertTrue(frames.acknowledge(freshTaxi, fresh));
    }

    @Test
    void legacyAndLevelScopedOffsetsDoNotLeakOrSkipTheHead() {
        var frames = new PlatformCarryFrames();
        long legacy = frames.add(STEP);
        long lift = frames.add(LIFT, STEP.scale(2));
        var elsewhere = new Scope(Level.NETHER, Source.FLOAT, 7, 42);
        long floating = frames.add(elsewhere, STEP.scale(4));
        assertEquals(STEP.scale(3), frames.offset(true, LIFT::equals));
        assertEquals(STEP.scale(2), frames.offset(false, LIFT::equals));
        assertEquals(STEP.scale(4), frames.offset(false, elsewhere::equals));
        assertFalse(frames.acknowledge(LIFT, legacy));
        assertFalse(frames.acknowledge(LIFT, lift));
        frames.acknowledge(legacy);
        assertTrue(frames.acknowledge(LIFT, lift));
        assertFalse(frames.acknowledge(FLOAT, floating)); // Same kind/watch/generation, wrong level.
        assertTrue(frames.acknowledge(elsewhere, floating));
    }
}
