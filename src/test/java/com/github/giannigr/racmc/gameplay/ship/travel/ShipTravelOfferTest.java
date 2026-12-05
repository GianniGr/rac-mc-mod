package com.github.giannigr.racmc.gameplay.ship.travel;

import static com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.MAX_TRAVEL_TICKS;
import static com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.MIN_TRAVEL_TICKS;
import static com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.NOVALIS;
import static com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.OFFER_TICKS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Probe;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Seat;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelOffer.Phase;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelOffer.Tick;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class ShipTravelOfferTest {
    private static final Seat SEAT = new Seat(12, UUID.randomUUID(), 7);
    private static final UUID REQUEST = UUID.randomUUID();

    @Test
    void boundToOneShipSeatRouteRequestAndServerIssuedOffer() {
        var offer = newOffer();
        assertTrue(offer.matches(SEAT, NOVALIS, REQUEST, offer.id));
        assertFalse(offer.matches(new Seat(13, SEAT.shipUuid(), SEAT.seatSession()), NOVALIS, REQUEST, offer.id));
        assertFalse(offer.matches(new Seat(12, UUID.randomUUID(), SEAT.seatSession()), NOVALIS, REQUEST, offer.id));
        assertFalse(offer.matches(new Seat(12, SEAT.shipUuid(), 8), NOVALIS, REQUEST, offer.id));
        assertFalse(offer.matches(SEAT, ResourceLocation.parse("racmc:veldin"), REQUEST, offer.id));
        assertFalse(offer.matches(SEAT, NOVALIS, UUID.randomUUID(), offer.id));
        var replacement = newOffer();
        assertNotEquals(offer.id, replacement.id);
        assertFalse(replacement.matches(SEAT, NOVALIS, REQUEST, offer.id));
    }

    @Test
    void expiresUnapprovedOfferAndRejectsLateOrRepeatedBlastOff() {
        var expired = newOffer();
        assertFalse(expired.accept(20));
        expired.publish(30);
        assertEquals(Tick.EXPIRE, expired.onTick(29));
        assertEquals(Tick.WAIT, expired.onTick(30 + OFFER_TICKS - 1));
        assertFalse(expired.accept(30 + OFFER_TICKS));
        var accepted = newOffer();
        accepted.publish(30);
        assertTrue(accepted.accept(30 + OFFER_TICKS - 1));
        assertFalse(accepted.accept(30 + OFFER_TICKS));
    }

    @Test
    void acceptedClockRequiresPresentationWithinBoundsAndCommitsOnlyOnce() {
        long start = 10;
        var early = newOffer();
        early.completePresentation();
        early.publish(start);
        early.completePresentation();
        assertTrue(early.accept(start));
        assertEquals(Tick.WAIT, early.onTick(start + MIN_TRAVEL_TICKS));
        early.completePresentation();
        early.completePresentation();
        assertFalse(early.beginCommit(start + MIN_TRAVEL_TICKS - 1));
        assertTrue(early.beginCommit(start + MIN_TRAVEL_TICKS));
        assertEquals(Phase.COMMITTING, early.phase());
        assertFalse(early.beginCommit(start + MIN_TRAVEL_TICKS + 1));

        var late = newOffer();
        late.publish(start);
        assertTrue(late.accept(start));
        assertEquals(Tick.WAIT, late.onTick(start + MAX_TRAVEL_TICKS - 1));
        late.completePresentation();
        assertEquals(Tick.COMMIT, late.onTick(start + MAX_TRAVEL_TICKS - 1));
        assertEquals(Tick.EXPIRE, late.onTick(start + MAX_TRAVEL_TICKS));
        assertFalse(late.beginCommit(start + MAX_TRAVEL_TICKS));
    }

    @Test
    void closingAfterReadinessPreventsLateCommitAndCannotReopen() {
        var offer = newOffer();
        offer.publish(30);
        assertTrue(offer.accept(32));
        offer.completePresentation();
        offer.close();
        offer.completePresentation();
        assertFalse(offer.beginCommit(32 + MIN_TRAVEL_TICKS));
        assertFalse(offer.accept(32 + MIN_TRAVEL_TICKS));
        assertEquals(Phase.CLOSED, offer.phase());
    }

    private static ShipTravelOffer newOffer() {
        return new ShipTravelOffer(new Probe(SEAT, NOVALIS, REQUEST));
    }
}
