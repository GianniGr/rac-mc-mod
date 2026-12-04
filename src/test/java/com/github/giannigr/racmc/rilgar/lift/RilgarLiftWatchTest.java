package com.github.giannigr.racmc.rilgar.lift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.novalis.platform.PlatformCarryFrames;
import com.github.giannigr.racmc.novalis.platform.PlatformMovement;
import com.github.giannigr.racmc.rilgar.lift.RilgarLiftMotion.State;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class RilgarLiftWatchTest {
    private static final Vec3 STEP = new Vec3(.0625, 0, 0);

    @Test
    void waitsForTheExactRebaseAndRetiresOnlyThatRidersCarries() {
        var watch = new RilgarLiftWatch(2, 0);
        var rider = new Movement();
        var other = new Movement();
        var otherWatch = new RilgarLiftWatch(3, 0);
        long sequence = rider.recordPlatformStep(STEP);
        watch.recorded(sequence);
        long later = rider.recordPlatformStep(STEP);
        watch.recorded(later);
        long otherSequence = other.recordPlatformStep(STEP);
        otherWatch.recorded(otherSequence);

        watch.reject(later + 1, rider, rider::teleport);
        assertEquals(0, rider.teleportId);
        watch.reject(sequence, rider, rider::teleport);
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

        long newCarry = rider.recordPlatformStep(STEP);
        watch.recorded(newCarry);
        watch.acknowledge(later, rider);
        assertEquals(STEP, rider.queue.offset());
        watch.acknowledge(newCarry, rider);
        assertEquals(Vec3.ZERO, rider.queue.offset());
        watch.reject(newCarry, rider, rider::teleport);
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
        @Override public long recordPlatformStep(Vec3 displacement) { return queue.add(displacement); }
        @Override public void acknowledgePlatformStep(long sequence) { queue.acknowledge(sequence); }
        @Override public boolean hasPlatformStep(long sequence) { return queue.contains(sequence); }
        @Override public int platformTeleportId() { return teleportId; }
    }
}
