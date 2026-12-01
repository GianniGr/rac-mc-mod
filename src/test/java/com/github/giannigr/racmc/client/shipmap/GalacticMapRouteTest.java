package com.github.giannigr.racmc.client.shipmap;

import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Failure;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Probe;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Seat;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Stage;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Status;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GalacticMapRouteTest {
    private final Seat seat = new Seat(11, UUID.randomUUID(), 7);
    private final UUID offer = UUID.randomUUID();
    private final GalacticMapRoute route = new GalacticMapRoute(seat);

    @Test
    void onlyMatchingAvailabilityEnablesOneExplicitBlastOff() {
        var probe = route.probe(5, 800);
        assertNull(route.blastOff(5, 800));
        assertFalse(route.receive(new Status(new Seat(seat.shipId(), seat.shipUuid(), 8), probe.route(),
                probe.requestId(), offer, Stage.AVAILABLE, Failure.NONE, 800), 6));
        assertFalse(route.receive(new Status(seat, ResourceLocation.parse("racmc:kerwan"),
                probe.requestId(), offer, Stage.AVAILABLE, Failure.NONE, 800), 6));
        assertFalse(route.receive(status(probe, ShipTravelNetwork.NO_OFFER, Stage.AVAILABLE, Failure.NONE, 800), 6));
        assertTrue(route.receive(status(probe, offer, Stage.AVAILABLE, Failure.NONE, 800), 6));
        assertNull(route.pendingOffer(), "A server availability reply doesn't submit Blast Off");
        assertNull(route.probe(100, 899), "An unexpired offer need not be requested again after browsing");
        var blastOff = route.blastOff(100, 899);
        assertEquals(probe.requestId(), blastOff.requestId());
        assertEquals(offer, blastOff.offerId());
        assertNull(route.blastOff(100, 899));
        assertFalse(route.receive(status(probe, UUID.randomUUID(), Stage.ACCEPTED, Failure.NONE, 900), 101));
        assertFalse(route.receive(status(probe, offer, Stage.ACCEPTED, Failure.NONE, 799), 101));
        assertTrue(route.receive(status(probe, offer, Stage.ACCEPTED, Failure.NONE, 900), 101));
        assertFalse(route.receive(status(probe, offer, Stage.ACCEPTED, Failure.NONE, 900), 101));
    }

    @Test
    void parkedDenialExpiryAndAbandonmentRequireFreshCorrelatedOffers() {
        var beforeParking = route.probe(0, 900);
        assertTrue(route.receive(status(beforeParking, ShipTravelNetwork.NO_OFFER,
                Stage.DENIED, Failure.NOT_PARKED, 900), 1));
        assertEquals(Failure.NOT_PARKED, route.failure());
        assertNull(route.blastOff(2, 902));
        var afterParking = route.probe(41, 940);
        assertNotEquals(beforeParking.requestId(), afterParking.requestId());
        assertFalse(route.receive(status(beforeParking, offer, Stage.AVAILABLE, Failure.NONE, 940), 42));
        assertTrue(route.receive(status(afterParking, offer, Stage.AVAILABLE, Failure.NONE, 940), 42));
        assertTrue(route.available(940 + ShipTravelNetwork.OFFER_TICKS - 1));
        assertNull(route.blastOff(242, 940 + ShipTravelNetwork.OFFER_TICKS));
        var refreshed = route.probe(242, 940 + ShipTravelNetwork.OFFER_TICKS);
        var newOffer = UUID.randomUUID();
        assertTrue(route.receive(status(refreshed, newOffer, Stage.AVAILABLE, Failure.NONE, 1141), 243));
        assertNotNull(route.blastOff(244, 1142));
        route.forget();
        assertFalse(route.receive(status(refreshed, newOffer, Stage.ACCEPTED, Failure.NONE, 1143), 245));
    }

    private Status status(Probe probe, UUID offerId, Stage stage, Failure failure, long tick) {
        return new Status(seat, probe.route(), probe.requestId(), offerId, stage, failure, tick);
    }
}
