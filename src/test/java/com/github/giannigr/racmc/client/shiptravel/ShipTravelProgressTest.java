package com.github.giannigr.racmc.client.shiptravel;

import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Failure;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Seat;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Stage;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Status;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ShipTravelProgressTest {
    private static final long ACCEPTED_TICK = 100;
    private final Seat seat = new Seat(12, UUID.randomUUID(), 3);
    private final UUID request = UUID.randomUUID();
    private final UUID offer = UUID.randomUUID();
    private final ShipTravelProgress trip = new ShipTravelProgress(
            status(Stage.ACCEPTED, Failure.NONE, ACCEPTED_TICK, offer));

    @Test
    void handoffRequiresFinalBlackThenMatchingAuthoritativeArrival() {
        long earliest = ACCEPTED_TICK + ShipTravelNetwork.MIN_TRAVEL_TICKS;
        assertFalse(trip.receive(status(Stage.ARRIVED, Failure.NONE, earliest, offer)));
        var completed = trip.complete();
        assertTrue(completed.complete());
        assertEquals(request, completed.requestId());
        assertEquals(offer, completed.offerId());
        assertNull(trip.complete());
        assertFalse(trip.arrived());
        assertFalse(trip.receive(status(Stage.ARRIVED, Failure.NONE, earliest, UUID.randomUUID())));
        assertFalse(trip.receive(status(Stage.ARRIVED, Failure.NONE, earliest - 1, offer)));
        assertFalse(trip.receive(status(Stage.ARRIVED, Failure.NONE,
                ACCEPTED_TICK + ShipTravelNetwork.MAX_TRAVEL_TICKS, offer)));
        assertTrue(trip.receive(status(Stage.ARRIVED, Failure.NONE, earliest, offer)));
        assertTrue(trip.arrived());
        assertNull(trip.abort());
        assertFalse(trip.receive(status(Stage.CANCELLED, Failure.CLIENT_ABORT, earliest + 1, offer)));
    }

    @Test
    void localFailureCanAbortEvenAfterBlackWhileServerCancellationEndsTheAttempt() {
        assertNotNull(trip.complete());
        assertFalse(trip.abort().complete());
        assertNull(trip.abort());
        assertFalse(trip.receive(status(Stage.ARRIVED, Failure.NONE,
                ACCEPTED_TICK + ShipTravelNetwork.MIN_TRAVEL_TICKS, offer)));

        var denied = new ShipTravelProgress(status(Stage.ACCEPTED, Failure.NONE, ACCEPTED_TICK, offer));
        assertTrue(denied.receive(status(Stage.CANCELLED, Failure.TRANSFER_DENIED, ACCEPTED_TICK + 1, offer)));
        assertFalse(denied.arrived());
        assertNull(denied.complete());
        assertNull(denied.abort());
    }

    private Status status(Stage stage, Failure failure, long tick, UUID offerId) {
        return new Status(seat, ShipTravelNetwork.NOVALIS, request, offerId, stage, failure, tick);
    }
}
