package com.github.giannigr.racmc.gameplay.collision;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Channel;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Frame;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Grip;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Input;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.MovingFrame;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.Phase;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.ShimmyFrame;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeNetwork.ShimmyInput;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.Set;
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
    void optionalShimmyRequiresBothSidesOfTheChannelAndAppliedHold() {
        var partial = Set.of(Input.TYPE, Frame.TYPE, ShimmyFrame.TYPE);
        assertNull(Channel.negotiate(true, type -> type != Frame.TYPE));
        assertEquals(Channel.BASE, Channel.negotiate(true, partial::contains));
        assertEquals(Channel.BASE, Channel.negotiate(false, type -> true));
        assertEquals(Channel.SHIMMY, Channel.negotiate(true, type -> true));

        var base = new Input(12, 1, false, false, false);
        assertSame(base, Channel.BASE.encode(base, 20, true, true, false));
        assertSame(base, Channel.SHIMMY.encode(base, -1, true, true, false));
        assertEquals(new ShimmyInput(base, 20, true, true, false), Channel.SHIMMY.encode(base, 20, true, true, false));
    }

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
    void optionalGripCodecKeepsAnIndependentExactFrameAndRejectsImpossibleMetadata() {
        var frame = frame(3, 17, 5, Phase.HOLD, false, Vec3.ZERO);
        var pivot = new Vec3(.2, 0, -.2);
        var stamp = new Rac1MovingLedge.Stamp(new Rac1MovingLedge.Key(DIMENSION, 7, ACTOR), 17, pivot);
        var lip = new Vec3(0, 1, -.3);
        var outward = new Vec3(0, 0, 1);
        var stationary = new Grip(frame, Channel.BASE, null, 51, 0x20, 13, lip, outward);
        var recoil = new Grip(frame, Channel.SHIMMY, stamp, 53, 0x25, 14, lip.subtract(pivot), outward);
        assertEquals(Channel.BASE, Channel.negotiate(true, Set.of(Input.TYPE, Frame.TYPE, Grip.TYPE)::contains));
        var bytes = new FriendlyByteBuf(Unpooled.buffer());
        try {
            for (var grip : List.of(stationary, recoil)) {
                assertTrue(grip.valid());
                Grip.CODEC.encode(bytes, grip);
                assertEquals(grip, Grip.CODEC.decode(bytes));
                assertFalse(bytes.isReadable());
            }
        } finally {
            bytes.release();
        }
        assertFalse(new Grip(frame, Channel.BASE, null, 50, 0x20, 13, lip, outward).valid());
        assertFalse(new Grip(frame, Channel.BASE, null, 51, 0x20, 14, lip, outward).valid());
        assertFalse(new Grip(frame, Channel.SHIMMY, stamp, 53, 0x22, 0, lip, outward).valid());
        assertFalse(new Grip(frame, Channel.BASE, null, 51, 0x24, 3, lip, outward).valid());
        assertFalse(new Grip(frame, Channel.BASE, null, 51, 0x21, 0, lip, Vec3.ZERO).valid());
        assertFalse(new Grip(frame, Channel.BASE, null, 51, 0x21, 0, lip.add(20, 0, 0), outward).valid());
        assertFalse(new Grip(frame, Channel.BASE, null, 51, 0x21, 0, new Vec3(Double.NaN, 0, 0), outward).valid());
    }

    @Test
    void lateralInputSharesTheEpochAndSerialAndCannotCrossTheHoldCut() {
        var controls = new Rac1LedgeNetwork.Controls(12);
        controls.offer(new ShimmyInput(new Input(12, 0, true, false, false), 20, false, true, false), 20);
        controls.recordHeldFrame(20);
        assertTrue(controls.at(20, true).jumpDown());
        assertFalse(controls.at(20, true).leftDown());
        controls.offer(new ShimmyInput(new Input(12, 1, false, false, false), 20, true, false, true), 21);
        assertTrue(controls.at(21, true).forwardDown());
        assertTrue(controls.at(21, true).rightDown());
        assertFalse(controls.at(21).rightDown());
        controls.offer(new ShimmyInput(new Input(11, 2, false, false, false), 20, false, true, false), 21);
        assertFalse(controls.at(21, true).leftDown());
        controls.recordHeldFrame(22);
        controls.offer(new ShimmyInput(new Input(12, 2, false, false, false), 21, false, true, false), 22);
        assertFalse(controls.at(22, true).leftDown(), "No accepted HOLD frame was sent for tick 21");
        controls.offer(new ShimmyInput(new Input(12, 3, false, false, false), 22, false, true, false), 24);
        assertTrue(controls.at(26, true).leftDown());
        assertFalse(controls.at(27, true).leftDown());
        controls.cutShimmy();
        controls.recordHeldFrame(27);
        controls.offer(new ShimmyInput(new Input(12, 4, false, true, false), 22, false, false, true), 27);
        assertTrue(controls.at(27, true).crouchDown());
        assertFalse(controls.at(27, true).rightDown(), "A prior grip's frame cannot steer a new grip");
        assertNull(controls.at(32, true));
    }

    @Test
    void shimmyCodecsKeepTheHeldFrameReferenceAndWrapTheSameAcceptedEndpoint() {
        var input = new ShimmyInput(new Input(3, 5, false, false, false), 16, false, true, false);
        var frame = new ShimmyFrame(frame(3, 17, 5, Phase.HOLD, false, new Vec3(5, 65, -12)));
        var bytes = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ShimmyInput.CODEC.encode(bytes, input);
            ShimmyFrame.CODEC.encode(bytes, frame);
            assertEquals(input, ShimmyInput.CODEC.decode(bytes));
            assertEquals(frame, ShimmyFrame.CODEC.decode(bytes));
            assertFalse(bytes.isReadable());
        } finally {
            bytes.release();
        }
    }

    @Test
    void movingWirePinsOrderAndExactPoseButCannotReplayAGroundedTerminal() {
        var key = new Rac1MovingLedge.Key(ResourceLocation.parse("racmc:kerwan_tower"), 7, new UUID(0, 3));
        var pivot = new Vec3(0, 0, .2);
        var pose = new Rac1MovingLedge.Stamp(key, 17, pivot);
        var start = new Vec3(5, 65, -12);
        var follow = start.add(pivot);
        var end = follow.add(.01, 0, 0);
        var frame = frame(3, 17, 5, Phase.HOLD, false, end);
        var accepted = new MovingFrame(frame, pose, Vec3.ZERO, start, List.of(follow, end));
        var bytes = new FriendlyByteBuf(Unpooled.buffer());
        try {
            assertTrue(accepted.valid());
            MovingFrame.CODEC.encode(bytes, accepted);
            assertEquals(accepted, MovingFrame.CODEC.decode(bytes));
            assertFalse(bytes.isReadable());
        } finally {
            bytes.release();
        }
        assertFalse(new MovingFrame(frame, pose, pivot, start, List.of(follow, end)).valid());
        assertFalse(new MovingFrame(frame(3, 18, 5, Phase.RELEASE, true, end),
                pose, Vec3.ZERO, start, List.of(follow, end)).valid());
    }

    @Test
    void pendingMovingInputCannotAcknowledgeAFrameOrEraseThePreviousFreshReceipt() {
        var controls = new Rac1LedgeNetwork.Controls(12);
        controls.recordHeldFrame(20);
        controls.offer(new Input(12, 0, false, false, false), 20);
        assertFalse(controls.appliedHold(20));
        controls.offer(new ShimmyInput(new Input(12, 1, false, false, false), 20, false, true, false), 21);
        assertTrue(controls.appliedHold(21));
        controls.offer(new Input(12, 2, false, false, false), 22);
        assertTrue(controls.appliedHold(24));
        assertFalse(controls.at(24, true).leftDown());
        assertFalse(controls.appliedHold(25));
        controls.cutShimmy();
        assertFalse(controls.appliedHold(23));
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
