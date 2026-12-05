package com.github.giannigr.racmc.levels.rac1.rilgar.lift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.State;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class RilgarLiftNetworkTest {
    @Test
    void roundTripsOnlyTaskRowsAndRecipientCarry() {
        var state = State.initial(0, 0);
        var rows = List.of(new RilgarLiftNetwork.Row(0, state), new RilgarLiftNetwork.Row(2, state),
                new RilgarLiftNetwork.Row(4, state));
        var snapshot = new RilgarLiftNetwork.Snapshot(1, 2, 5, rows, 11, new Vec3(.1, -.02, .04));
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            RilgarLiftNetwork.Snapshot.CODEC.encode(buf, snapshot);
            assertEquals(snapshot, RilgarLiftNetwork.Snapshot.CODEC.decode(buf));
            assertEquals(0, buf.readableBytes());
            assertThrows(IllegalArgumentException.class,
                    () -> new RilgarLiftNetwork.Snapshot(1, 2, 5, rows, 0, snapshot.carry()));
            assertThrows(IllegalArgumentException.class,
                    () -> new RilgarLiftNetwork.Snapshot(1, 2, 5, rows, 11, new Vec3(Double.NaN, 0, 0)));
            var baseline = new RilgarLiftNetwork.Baseline(
                    new RilgarLiftNetwork.Snapshot(1, 2, 7, rows, 0, Vec3.ZERO), 11, 12);
            RilgarLiftNetwork.Baseline.CODEC.encode(buf, baseline);
            assertEquals(baseline, RilgarLiftNetwork.Baseline.CODEC.decode(buf));
            assertEquals(0, buf.readableBytes());
            var cancellation = new RilgarLiftNetwork.Cancellation(1, 2, 7, 11, 12);
            RilgarLiftNetwork.Cancellation.CODEC.encode(buf, cancellation);
            assertEquals(cancellation, RilgarLiftNetwork.Cancellation.CODEC.decode(buf));
            assertEquals(0, buf.readableBytes());
            assertThrows(IllegalArgumentException.class, () -> new RilgarLiftNetwork.Cancellation(1, 2, 7, 12, 11));
        } finally {
            buf.release();
        }
    }

    @Test
    void unknownPhaseIsNotAnAcceptedFrame() {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buf.writeVarLong(1);
            buf.writeVarLong(1);
            buf.writeVarLong(1);
            buf.writeVarLong(0);
            buf.writeByte(255);
            buf.writeByte(0);
            assertThrows(DecoderException.class, () -> RilgarLiftNetwork.Snapshot.CODEC.decode(buf));
        } finally {
            buf.release();
        }
    }
}
