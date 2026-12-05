package com.github.giannigr.racmc.gameplay.weapons.visibomb;

import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VisibombMotionTest {
    @Test void turnPitchBoostAndFlightClockStayBounded() {
        int full = VisibombMotion.MAX_STEER_UNITS;
        var straight = VisibombMotion.Flight.launch(179.8F, 0);
        var steered = straight.advance(1, full, -full, true);
        assertEquals(straight.yaw(), steered.yaw());
        assertEquals(straight.pitch(), steered.pitch());
        assertTrue(steered.speed() > 0);
        steered = steered.advance(2, full, -full, true);
        assertEquals(-172.7F, steered.yaw(), .0001F);
        assertEquals(-7.5F, steered.pitch());
        var neutral = steered.advance(3, 0, 0, true);
        assertEquals(steered.yaw(), neutral.yaw());
        assertEquals(steered.pitch(), neutral.pitch());
        var reversed = neutral.advance(4, Integer.MIN_VALUE, Integer.MAX_VALUE, true);
        assertEquals(straight.yaw(), reversed.yaw(), .0001F);
        assertEquals(straight.pitch(), reversed.pitch());
        for (int tick = 3; tick < VisibombMotion.FLIGHT_TICKS; tick++) {
            straight = straight.advance(tick, 0, 0, false);
            var next = steered.advance(tick, full, -full, true);
            assertEquals(7.5F, Mth.wrapDegrees(next.yaw() - steered.yaw()), .0001F);
            assertTrue(Math.abs(next.pitch() - steered.pitch()) <= 7.5F);
            steered = next;
            assertTrue(Math.abs(steered.pitch()) <= 89.9F);
            assertTrue(Math.abs(steered.yaw()) <= 180F);
            assertTrue(steered.speed() <= VisibombMotion.BOOST);
            assertEquals(1, steered.direction().length(), .0001);
        }
        assertEquals(1.2, straight.speed(), .0001);
        assertEquals(1.7, steered.speed(), .0001);
        assertEquals(20, VisibombMotion.REARM_TICKS);
        assertEquals(1000, VisibombMotion.FLIGHT_TICKS);
    }

    @Test void sustainedTurnFollowsTheMeasuredCruiseAndBoostPaths() {
        assertTurnPath(false, 1.2, 18.348, 12.974);
        assertTurnPath(true, 1.7, 25.993, 18.380);
    }

    private static void assertTurnPath(boolean boost, double speed, double diameter, double quarterTurnDistance) {
        var flight = VisibombMotion.Flight.launch(0, 0);
        for (int tick = 1; tick <= 900; tick++) flight = flight.advance(tick, 0, 0, boost);
        var point = Vec3.ZERO;
        for (int step = 1; step <= 48; step++) {
            flight = flight.advance(900 + step, VisibombMotion.MAX_STEER_UNITS, 0, boost);
            point = point.add(flight.direction().scale(flight.speed()));
            if (step == 12) {
                assertEquals(90, flight.yaw());
                assertEquals(quarterTurnDistance, point.length(), .002);
            }
            if (step == 24) assertEquals(diameter, point.length(), .002);
        }
        assertEquals(speed, flight.speed(), .0001);
        assertEquals(0, flight.yaw());
        assertEquals(0, point.length(), .002); // Vec3.directionFromRotation uses Minecraft's finite trig table.
    }

    @Test void nativeHandOrientationProducesMirroredLoadedMuzzleMath() {
        var eye = new Vec3(8, 3, 5);
        var right = VisibombMotion.muzzle(eye, 37, 42, false);
        var left = VisibombMotion.muzzle(eye, 37, 42, true);
        var forward = Vec3.directionFromRotation(42, 37).normalize();
        assertEquals(.48, right.distanceTo(left), .00001);
        assertEquals(.68, right.subtract(eye).dot(forward), .00001);
        assertEquals(.68, left.subtract(eye).dot(forward), .00001);
        assertTrue(right.distanceToSqr(eye) < 1);
    }

    @Test void wireInputsContainOnlySessionTokenAndSmallControls() {
        var id = UUID.randomUUID();
        var control = new VisibombNetwork.Control(id, -120, 120,
                VisibombNetwork.BOOST | VisibombNetwork.DETONATE);
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            VisibombNetwork.Control.CODEC.encode(buffer, control);
            assertEquals(19, buffer.readableBytes());
            assertEquals(control, VisibombNetwork.Control.CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
            assertThrows(IllegalArgumentException.class, () -> new VisibombNetwork.Control(id, 121, 0, 0));
            assertThrows(IllegalArgumentException.class, () -> new VisibombNetwork.Control(id, 0, -121, 0));
            assertThrows(IllegalArgumentException.class, () -> new VisibombNetwork.Control(id, 0, -128, 0));
            assertThrows(IllegalArgumentException.class, () -> new VisibombNetwork.Control(id, 0, 0, 8));
            assertThrows(IllegalArgumentException.class, () -> new VisibombNetwork.Control(new UUID(0, 0), 0, 0, 0));
            buffer.writeUUID(id).writeByte(0).writeByte(0).writeByte(0x80);
            assertThrows(IllegalArgumentException.class, () -> VisibombNetwork.Control.CODEC.decode(buffer));
            buffer.writeUUID(id).writeByte(0x7f).writeByte(0).writeByte(0);
            assertThrows(IllegalArgumentException.class, () -> VisibombNetwork.Control.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test void flightFrameRejectsMalformedBoundsAndRoundTripsTrustedIdentity() {
        var owner = UUID.randomUUID();
        var token = UUID.randomUUID();
        var key = ResourceLocation.withDefaultNamespace("overworld");
        var kind = VisibombNetwork.Kind.BLAST;
        var frame = new VisibombNetwork.Frame(kind, owner, token, 19, key, 100, new Vec3(1, -30, -1));
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            VisibombNetwork.Frame.CODEC.encode(buffer, frame);
            assertEquals(frame, VisibombNetwork.Frame.CODEC.decode(buffer));
            assertThrows(IllegalArgumentException.class, () ->
                    new VisibombNetwork.Frame(kind, owner, token, 19, key, 100, new Vec3(Double.NaN, 0, 0)));
            assertThrows(IllegalArgumentException.class, () ->
                    new VisibombNetwork.Frame(kind, owner, token, -1, key, 100, Vec3.ZERO));
            assertThrows(IllegalArgumentException.class, () ->
                    new VisibombNetwork.Frame(VisibombNetwork.Kind.DRY, owner, token, 1, key, 100, Vec3.ZERO));
        } finally {
            buffer.release();
        }
    }
}
