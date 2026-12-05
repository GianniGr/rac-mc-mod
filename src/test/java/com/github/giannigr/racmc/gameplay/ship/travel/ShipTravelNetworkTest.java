package com.github.giannigr.racmc.gameplay.ship.travel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.BlastOff;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Failure;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Presentation;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Probe;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Seat;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Stage;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Status;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class ShipTravelNetworkTest {
    private static final Seat SEAT = new Seat(1234, UUID.randomUUID(), 27);
    private static final UUID REQUEST = UUID.randomUUID();
    private static final UUID OFFER = UUID.randomUUID();
    private static final ResourceLocation ROUTE = ShipTravelNetwork.NOVALIS;

    @Test
    void roundTripsAllCorrelationAndStatusMessages() {
        assertEquals("racmc:ship_travel_probe", Probe.TYPE.id().toString());
        assertEquals("racmc:ship_travel_blast_off", BlastOff.TYPE.id().toString());
        assertEquals("racmc:ship_travel_presentation", Presentation.TYPE.id().toString());
        assertEquals("racmc:ship_travel_status", Status.TYPE.id().toString());
        assertEquals("racmc:novalis", ROUTE.toString());
        roundTrip(Probe.CODEC, new Probe(SEAT, ROUTE, REQUEST));
        roundTrip(BlastOff.CODEC, new BlastOff(SEAT, ROUTE, REQUEST, OFFER));
        roundTrip(Presentation.CODEC, new Presentation(SEAT, ROUTE, REQUEST, OFFER, true));
        roundTrip(Presentation.CODEC, new Presentation(SEAT, ROUTE, REQUEST, OFFER, false));
        roundTrip(Status.CODEC, new Status(SEAT, ROUTE, REQUEST, OFFER, Stage.AVAILABLE, Failure.NONE, 400));
        roundTrip(Status.CODEC, new Status(SEAT, ROUTE, REQUEST, OFFER, Stage.ACCEPTED, Failure.NONE, 430));
        roundTrip(Status.CODEC, new Status(SEAT, ROUTE, REQUEST, OFFER, Stage.ARRIVED, Failure.NONE, 630));
        roundTrip(Status.CODEC,
                new Status(SEAT, ROUTE, REQUEST, OFFER, Stage.CANCELLED, Failure.ARRIVAL_BLOCKED, 630));
        roundTrip(Status.CODEC,
                new Status(SEAT, ROUTE, REQUEST, ShipTravelNetwork.NO_OFFER, Stage.DENIED, Failure.NOT_PARKED, 400));
    }

    @Test
    void rejectsUnboundedRouteAndUnknownStatusValues() {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buf.writeVarInt(SEAT.shipId()).writeUUID(SEAT.shipUuid()).writeInt(SEAT.seatSession());
            buf.writeUtf("racmc:" + "x".repeat(65));
            buf.writeUUID(REQUEST);
            assertThrows(DecoderException.class, () -> Probe.CODEC.decode(buf));

            buf.clear();
            Status.CODEC.encode(buf, new Status(SEAT, ROUTE, REQUEST, OFFER, Stage.ARRIVED, Failure.NONE, 630));
            buf.setByte(buf.writerIndex() - Long.BYTES - 2, 255);
            assertThrows(DecoderException.class, () -> Status.CODEC.decode(buf));
        } finally {
            buf.release();
        }
    }

    @Test
    void rilgarUsesTheExistingRouteCorrelatedWireFormat() {
        var route = ShipTravelNetwork.RILGAR;
        assertEquals("racmc:rilgar", route.toString());
        roundTrip(Probe.CODEC, new Probe(SEAT, route, REQUEST));
        roundTrip(BlastOff.CODEC, new BlastOff(SEAT, route, REQUEST, OFFER));
        roundTrip(Presentation.CODEC, new Presentation(SEAT, route, REQUEST, ShipTravelNetwork.NO_OFFER, false));
        roundTrip(Status.CODEC, new Status(SEAT, route, REQUEST, OFFER, Stage.ARRIVED, Failure.NONE, 630));
        roundTrip(Status.CODEC, new Status(SEAT, route, REQUEST, OFFER, Stage.CANCELLED, Failure.ARRIVAL_BLOCKED, 630));
    }

    @Test
    void aridiaUsesAsynchronousPreparationAndTheExistingWireFormat() {
        var route = ShipTravelNetwork.ARIDIA;
        assertEquals("racmc:aridia", route.toString());
        assertTrue(ShipTravelNetwork.supportsRoute(route));
        assertTrue(ShipTravelNetwork.usesAsyncArrival(route));
        assertFalse(ShipTravelNetwork.supportsRoute(ResourceLocation.withDefaultNamespace("aridia")));
        assertTrue(ShipTravelNetwork.supportsRoute(ShipTravelNetwork.NOVALIS));
        assertFalse(ShipTravelNetwork.usesAsyncArrival(ShipTravelNetwork.NOVALIS));
        assertTrue(ShipTravelNetwork.usesAsyncArrival(ShipTravelNetwork.KERWAN));
        assertTrue(ShipTravelNetwork.usesAsyncArrival(ShipTravelNetwork.RILGAR));
        roundTrip(Probe.CODEC, new Probe(SEAT, route, REQUEST));
        roundTrip(BlastOff.CODEC, new BlastOff(SEAT, route, REQUEST, OFFER));
        roundTrip(Presentation.CODEC, new Presentation(SEAT, route, REQUEST, OFFER, true));
        roundTrip(Status.CODEC, new Status(SEAT, route, REQUEST, OFFER, Stage.ARRIVED, Failure.NONE, 630));
    }

    private static <T> void roundTrip(StreamCodec<FriendlyByteBuf, T> codec, T packet) {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            codec.encode(buf, packet);
            assertEquals(packet, codec.decode(buf));
            assertEquals(0, buf.readableBytes());
        } finally {
            buf.release();
        }
    }
}
