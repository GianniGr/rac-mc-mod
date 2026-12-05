package com.github.giannigr.racmc.levels.rac1.rilgar.buttons;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.github.giannigr.racmc.levels.rac1.rilgar.buttons.RilgarFloorButtons.FrameStamp;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

class RilgarButtonNetworkTest {
    @Test
    void transportsTheIndependentAcceptedPhaseAndAvailabilityOfEachPlate() {
        verify(new RilgarButtonNetwork.Snapshot(5, 6, 12, new FrameStamp(1071, 15, true, true)));
        verify(new RilgarButtonNetwork.Snapshot(5, 6, 8, new FrameStamp(1072, 38, true, false)));
        verify(new RilgarButtonNetwork.Snapshot(5, 6, 9, new FrameStamp(1072, 38, false, false)));
    }

    @Test
    void refusesTheSewerPlateAnUnacceptedSourceStepAndAnImpossibleAvailabilityFlag() {
        refuse(new FrameStamp(1091, 3, true, true));
        refuse(new FrameStamp(1071, 31, true, true));
        refuse(new FrameStamp(1072, 3, false, true));
    }

    private static void verify(RilgarButtonNetwork.Snapshot snapshot) {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            RilgarButtonNetwork.Snapshot.CODEC.encode(buffer, snapshot);
            assertEquals(snapshot, RilgarButtonNetwork.Snapshot.CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    private static void refuse(FrameStamp stamp) {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            RilgarButtonNetwork.Snapshot.CODEC.encode(buffer, new RilgarButtonNetwork.Snapshot(5, 6, 12, stamp));
            assertThrows(DecoderException.class, () -> RilgarButtonNetwork.Snapshot.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }
}
