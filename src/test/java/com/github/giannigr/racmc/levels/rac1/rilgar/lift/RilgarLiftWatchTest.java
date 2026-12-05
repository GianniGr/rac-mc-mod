package com.github.giannigr.racmc.levels.rac1.rilgar.lift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Scope;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryFrames.Source;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformMovement;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.State;
import java.util.List;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class RilgarLiftWatchTest {
    private static final Vec3 STEP = new Vec3(.0625, 0, 0);

    @Test
    void waitsForTheExactRebaseAndRetiresOnlyThatRidersCarries() {
        var watch = new RilgarLiftWatch(new Scope(Level.OVERWORLD, Source.LIFT, 1, 2), 0);
        var rider = new Movement();
        var other = new Movement();
        var otherWatch = new RilgarLiftWatch(new Scope(Level.OVERWORLD, Source.LIFT, 1, 3), 0);
        var taxi = new Scope(Level.OVERWORLD, Source.TAXI, 1, 2);
        var floating = new Scope(Level.OVERWORLD, Source.FLOAT, 1, 2);
        long sequence = rider.queue.add(taxi, STEP);
        long lift = rider.queue.add(watch.scope, STEP);
        long later = rider.queue.add(floating, STEP);
        long otherSequence = other.queue.add(otherWatch.scope, STEP);

        watch.acknowledge(sequence, rider);
        watch.acknowledge(lift, rider);
        assertEquals(STEP.scale(3), rider.queue.offset());
        assertFalse(rider.queue.canCorrect(watch.scope, sequence));
        assertFalse(rider.queue.canCorrect(floating, later));
        assertTrue(rider.queue.canCorrect(taxi, sequence));
        rider.teleport();
        watch.rebasing(sequence, later, rider.teleportId);
        assertEquals(Vec3.ZERO, rider.queue.offset());
        assertEquals(STEP, other.queue.offset());
        assertTrue(otherWatch.canCarry(other));
        assertFalse(watch.canCarry(rider));
        assertNull(watch.baseline(rider, rider::teleport, snapshot()));

        rider.teleport(); // A newer vanilla correction cannot acknowledge the first one.
        rider.awaiting = false;
        assertNull(watch.baseline(rider, rider::teleport, snapshot()));
        assertEquals(3, rider.teleportId);
        rider.awaiting = false;
        var baseline = watch.baseline(rider, rider::teleport, snapshot());
        assertNotNull(baseline);
        assertEquals(sequence, baseline.rejectedCarry());
        assertEquals(later, baseline.retiredThrough());
        assertEquals(2, baseline.snapshot().watch());
        assertTrue(watch.canCarry(rider));

        long newCarry = rider.queue.add(watch.scope, STEP);
        watch.acknowledge(lift, rider);
        assertEquals(STEP, rider.queue.offset());
        watch.acknowledge(newCarry, rider);
        assertEquals(Vec3.ZERO, rider.queue.offset());
        assertFalse(rider.queue.canCorrect(watch.scope, newCarry));
        assertEquals(3, rider.teleportId);
        otherWatch.acknowledge(otherSequence, other);
        assertEquals(Vec3.ZERO, other.queue.offset());
    }

    private static RilgarLiftNetwork.Snapshot snapshot() {
        var row = new RilgarLiftNetwork.Row(0, State.initial(0, 0));
        return new RilgarLiftNetwork.Snapshot(1, 2, 8, List.of(row, row, row), 0, Vec3.ZERO);
    }

    private static final class Movement implements PlatformMovement {
        final PlatformCarryFrames queue = new PlatformCarryFrames();
        int teleportId;
        boolean awaiting;

        void teleport() {
            queue.clear();
            teleportId++;
            awaiting = true;
        }

        @Override public boolean canCarryOnPlatform() { return !awaiting && queue.hasCapacity(); }
        @Override public boolean canCarryOnPlatform(Scope scope) { return canCarryOnPlatform(); }
        @Override public boolean acknowledgePlatformStep(Scope scope, long sequence) {
            return !awaiting && queue.acknowledge(scope, sequence);
        }
        @Override public long recordPlatformStep(Vec3 displacement) { return queue.add(displacement); }
        @Override public void acknowledgePlatformStep(long sequence) { queue.acknowledge(sequence); }
        @Override public boolean hasPlatformStep(long sequence) { return queue.contains(sequence); }
        @Override public int platformTeleportId() { return teleportId; }
    }
}
