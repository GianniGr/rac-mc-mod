package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.levels.rac1.rilgar.taxi.RilgarTaxiRideNetwork.Ack;
import com.github.giannigr.racmc.levels.rac1.rilgar.taxi.RilgarTaxiRideNetwork.Update;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Pose;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class RilgarTaxiRideNetworkTest {
    private static final RilgarCabFrame FRAME = new RilgarCabFrame(RilgarTaxiCollision.WATERFRONT_CAB, 14, 8,
            new Pose(new Vec3(61.976768493652344, 55.999876976013184, 122.32255744934082), 178.4f), false);

    @Test
    void trackedFrameAndRiderReceiptPreserveTheSameExactPose() {
        assertEquals(FRAME, RilgarCabFrame.unpack(FRAME.packed()));
        for (var update : new Update[]{
                new Update(3, 5, 37, FRAME, -1, 0, Vec3.ZERO),
                new Update(3, 5, 37, FRAME, 7, 42, new Vec3(.31, -.12, .09))}) {
            var buf = new FriendlyByteBuf(Unpooled.buffer());
            try {
                Update.CODEC.encode(buf, update);
                assertEquals(update, Update.CODEC.decode(buf));
                assertFalse(buf.isReadable());
                var ack = new Ack(update.generation(), update.watch(), update.frame().revision(), update.sequence(), true);
                Ack.CODEC.encode(buf, ack);
                assertEquals(ack, Ack.CODEC.decode(buf));
                assertFalse(buf.isReadable());
            } finally {
                buf.release();
            }
        }
    }

    @Test
    void rejectsSkippedPredecessorsOversizedCarryAndMotionInABaseline() {
        var carry = new Vec3(.4, 0, 0);
        assertThrows(IllegalArgumentException.class, () -> new Update(3, 5, 37, FRAME, 6, 42, carry));
        assertThrows(IllegalArgumentException.class, () -> new Update(3, 5, 37, FRAME, 7, 42, new Vec3(2, 0, 0)));
        assertThrows(IllegalArgumentException.class, () -> new Update(3, 5, 37, FRAME, -1, 0, carry));
    }

    @Test
    void legalPivotStepAndTurnCanProduceAnIllegalReceiptForTheSecondRider() {
        var source = new Pose(new Vec3(48, 82.7, 65), 0);
        var edge = source.pivot().add(1.25, 0, 0);
        var turning = new Pose(source.pivot(), 25);
        var chord = source.carryTo(turning, edge).subtract(edge);
        var target = new Pose(source.pivot().add(chord.normalize().scale(.58)), 25);
        var frame = new RilgarCabFrame(FRAME.placement(), FRAME.incarnation(), 8, target, false);
        var first = source.carryTo(target, source.pivot()).subtract(source.pivot());
        var second = source.carryTo(target, edge).subtract(edge);

        assertEquals(.58, first.length(), 1E-12);
        assertTrue(second.length() > 1.12 && second.length() < 1.13);
        assertEquals(first, new Update(3, 5, 37, frame, 7, 42, first).carry());
        assertEquals("Invalid standing taxi update", assertThrows(IllegalArgumentException.class,
                () -> new Update(3, 6, 37, frame, 7, 43, second)).getMessage());
    }

    @Test
    void frameOnlyAdvanceKeepsTheWatchAndTheStrictCarryLimit() {
        var turned = new RilgarCabFrame(FRAME.placement(), FRAME.incarnation(), 8,
                new Pose(FRAME.pose().pivot(), FRAME.pose().yaw() + 10), false);
        assertEquals(5, new Update(3, 5, 37, turned, -1, 0, Vec3.ZERO).watch());
        assertEquals(42, new Update(3, 5, 37, turned, 7, 42, new Vec3(1, 0, 0)).sequence());
        assertThrows(IllegalArgumentException.class, () -> new Update(3, 5, 37, turned, 7, 42, Vec3.ZERO));
        assertThrows(IllegalArgumentException.class,
                () -> new Update(3, 5, 37, turned, 7, 42, new Vec3(Double.NaN, 0, 0)));
    }
}
