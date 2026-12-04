package com.github.giannigr.racmc.collision;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.collision.Rac1LedgeNetwork.Frame;
import com.github.giannigr.racmc.collision.Rac1LedgeNetwork.Input;
import com.github.giannigr.racmc.collision.Rac1LedgeNetwork.Phase;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionIdentity;
import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class Rac1LedgeNetworkTest {
    private static final UUID ACTOR = new UUID(0, 1);
    private static final ResourceLocation DIMENSION = ResourceLocation.parse("racmc:novalis");
    private static final NovalisCollisionIdentity GEOMETRY = new NovalisCollisionIdentity(2, "a".repeat(64));

    @Test
    void wrongEpochReplayAndTooFarAheadCannotRefreshControls() {
        var controls = new Rac1LedgeNetwork.Controls(12);
        controls.offer(new Input(11, 0, true, false, false), 20);
        controls.offer(new Input(12, Long.MAX_VALUE, true, false, false), 20);
        assertNull(controls.at(20));
        controls.offer(new Input(12, 0, false, false, true), 20);
        assertNull(controls.at(19));
        assertTrue(controls.at(24).backIntent());
        controls.offer(new Input(12, 0, true, true, false), 24);
        assertNull(controls.at(25));
        controls.offer(new Input(12, 1, true, true, false), 25);
        assertTrue(controls.at(25).jumpDown());
        assertTrue(controls.at(25).crouchDown());
        assertEquals(1, controls.acknowledged());
    }

    @Test
    void framesOrderWithinIncarnationAndCannotSuggestAStationaryGroundedHang() {
        var first = frame(3, 15, 2, Phase.HOLD, false, Vec3.ZERO);
        assertTrue(first.valid());
        assertFalse(frame(3, 15, 3, Phase.HOLD, false, Vec3.ZERO).follows(first));
        assertFalse(frame(3, 16, 1, Phase.HOLD, false, Vec3.ZERO).follows(first));
        assertFalse(frame(2, 20, 3, Phase.HOLD, false, Vec3.ZERO).follows(first));
        assertTrue(frame(4, 0, -1, Phase.IDLE, true, Vec3.ZERO).follows(first));
        assertFalse(frame(3, 16, 3, Phase.HOLD, true, Vec3.ZERO).valid());
        assertFalse(frame(3, 16, -1, Phase.HOLD, false, Vec3.ZERO).valid());
        assertFalse(frame(3, 16, 3, Phase.RELEASE, true, new Vec3(0, Double.NaN, 0)).valid());
    }

    @Test
    void codecsPreserveOnlyControlsAndTheAcceptedGroundedEndpoint() {
        var input = new Input(3, 4, true, false, true);
        var frame = frame(3, 16, 4, Phase.RELEASE, true, new Vec3(5, 65, -12));
        var bytes = new FriendlyByteBuf(Unpooled.buffer());
        try {
            Input.CODEC.encode(bytes, input);
            Frame.CODEC.encode(bytes, frame);
            assertEquals(input, Input.CODEC.decode(bytes));
            assertEquals(frame, Frame.CODEC.decode(bytes));
            assertFalse(bytes.isReadable());
        } finally {
            bytes.release();
        }
    }

    private static Frame frame(long epoch, long tick, long ack, Phase phase, boolean ground, Vec3 feet) {
        return new Frame(1, ACTOR, DIMENSION, GEOMETRY, epoch, tick, ack, phase, feet, ground);
    }
}
