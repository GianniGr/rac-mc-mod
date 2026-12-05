package com.github.giannigr.racmc.presentation.client.shipmap;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Failure;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Probe;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Seat;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Stage;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Status;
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
        route.view(ShipTravelNetwork.NOVALIS);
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
        route.view(ShipTravelNetwork.NOVALIS);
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

    @Test
    void switchingDestinationDiscardsTheOldOfferAndCancelsKerwanPreparation() {
        route.view(GalacticMapRoute.destination(1));
        var novalis = route.probe(5, 800);
        assertTrue(route.receive(status(novalis, offer, Stage.AVAILABLE, Failure.NONE, 800), 6));

        route.view(GalacticMapRoute.destination(3));
        assertFalse(route.available(801));
        var kerwan = route.probe(6, 801);
        assertEquals(ShipTravelNetwork.KERWAN, kerwan.route());
        assertEquals(kerwan.requestId(), route.abandon().requestId());
        assertEquals(ShipTravelNetwork.NO_OFFER, route.abandon().offerId());
        assertFalse(route.receive(status(novalis, offer, Stage.AVAILABLE, Failure.NONE, 801), 7));
        var kerwanOffer = UUID.randomUUID();
        assertTrue(route.receive(status(kerwan, kerwanOffer, Stage.AVAILABLE, Failure.NONE, 801), 7));
        assertEquals(kerwanOffer, route.abandon().offerId());
        assertEquals(ShipTravelNetwork.KERWAN, route.blastOff(7, 801).route());
        assertTrue(route.receive(status(kerwan, kerwanOffer, Stage.ACCEPTED, Failure.NONE, 802), 8));
        assertNull(route.abandon(), "The accepted flight screen takes ownership of this trip");
    }

    @Test
    void aridiaUsesDestinationTwoAndRequiresAnOfferForItsOwnProbe() {
        assertEquals(2, Rac1ArtLevel.ARIDIA.number());
        assertEquals(ShipTravelNetwork.ARIDIA, GalacticMapRoute.destination(2));
        route.view(GalacticMapRoute.destination(2));
        var aridia = route.probe(5, 800);
        assertEquals(ShipTravelNetwork.ARIDIA, aridia.route());
        assertEquals(new ShipTravelNetwork.Presentation(seat, aridia.route(), aridia.requestId(),
                ShipTravelNetwork.NO_OFFER, false), route.abandon());
        assertFalse(route.receive(new Status(seat, ShipTravelNetwork.NOVALIS, aridia.requestId(),
                offer, Stage.AVAILABLE, Failure.NONE, 800), 6));
        assertNull(route.blastOff(6, 800));
        assertTrue(route.receive(status(aridia, offer, Stage.AVAILABLE, Failure.NONE, 800), 6));
        assertEquals(new ShipTravelNetwork.BlastOff(seat, aridia.route(), aridia.requestId(), offer),
                route.blastOff(7, 801));
        assertNull(route.blastOff(7, 801));
        route.view(GalacticMapRoute.destination(3));
        assertFalse(route.receive(status(aridia, offer, Stage.ACCEPTED, Failure.NONE, 802), 8));
    }

    @Test
    void originalRilgarIdUsesItsOwnOfferAndCancelsOnSelectionChange() {
        assertEquals(5, Rac1ArtLevel.RILGAR_RACE_COURSE.number());
        assertEquals(ShipTravelNetwork.RILGAR, GalacticMapRoute.destination(5));
        assertNull(GalacticMapRoute.destination(6), "Original display order puts slot 6 ahead of 5");
        route.view(GalacticMapRoute.destination(5));
        var rilgar = route.probe(5, 800);
        assertEquals(new ShipTravelNetwork.Presentation(seat, rilgar.route(), rilgar.requestId(),
                ShipTravelNetwork.NO_OFFER, false), route.abandon());
        assertFalse(route.receive(new Status(seat, ShipTravelNetwork.KERWAN, rilgar.requestId(),
                offer, Stage.AVAILABLE, Failure.NONE, 800), 6));
        assertTrue(route.receive(status(rilgar, offer, Stage.AVAILABLE, Failure.NONE, 800), 6));
        assertEquals(offer, route.abandon().offerId());
        assertEquals(new ShipTravelNetwork.BlastOff(seat, ShipTravelNetwork.RILGAR, rilgar.requestId(), offer),
                route.blastOff(7, 801));
        route.view(GalacticMapRoute.destination(3));
        assertFalse(route.receive(status(rilgar, offer, Stage.ACCEPTED, Failure.NONE, 801), 7));
    }

    private Status status(Probe probe, UUID offerId, Stage stage, Failure failure, long tick) {
        return new Status(seat, probe.route(), probe.requestId(), offerId, stage, failure, tick);
    }
}
