package com.github.giannigr.racmc.client.shipmap;

import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.BlastOff;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Failure;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Probe;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Seat;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Stage;
import com.github.giannigr.racmc.ship.travel.ShipTravelNetwork.Status;
import java.util.UUID;

/** Availability and one deliberate confirmation for the current map/pilot. */
final class GalacticMapRoute {
    private static final int RESPONSE_TICKS = 100;
    private static final int DENIED_RETRY_TICKS = 40;
    private final Seat seat;
    private UUID request;
    private Status availability;
    private long nextProbe;
    private boolean awaitingAcceptance;

    GalacticMapRoute(Seat seat) {
        this.seat = seat;
    }

    Probe probe(long clientTick, long serverTimeEstimate) {
        if (awaitingAcceptance || clientTick < nextProbe || available(serverTimeEstimate)) return null;
        request = UUID.randomUUID();
        nextProbe = clientTick + RESPONSE_TICKS;
        return new Probe(seat, ShipTravelNetwork.NOVALIS, request);
    }

    boolean available(long serverTimeEstimate) {
        return currentOffer() && availability.stage() == Stage.AVAILABLE
                && serverTimeEstimate - availability.serverTick() < ShipTravelNetwork.OFFER_TICKS;
    }

    Failure failure() {
        return availability == null ? Failure.NONE : availability.failure();
    }

    BlastOff blastOff(long clientTick, long serverTimeEstimate) {
        if (awaitingAcceptance || !available(serverTimeEstimate)) return null;
        awaitingAcceptance = true;
        nextProbe = clientTick + RESPONSE_TICKS;
        return new BlastOff(seat, ShipTravelNetwork.NOVALIS, request, availability.offerId());
    }

    Status pendingOffer() {
        return awaitingAcceptance ? availability : null;
    }

    boolean responseTimedOut(long clientTick) {
        return awaitingAcceptance && clientTick >= nextProbe;
    }

    boolean receive(Status status, long clientTick) {
        if (!status.requestId().equals(request) || !seat.equals(status.seat())
                || !status.route().equals(ShipTravelNetwork.NOVALIS)) return false;
        if (awaitingAcceptance) {
            if (!status.offerId().equals(availability.offerId()) || status.serverTick() < availability.serverTick()
                    || (status.stage() != Stage.ACCEPTED && status.stage() != Stage.DENIED)) return false;
        } else {
            if (currentOffer()) return false;
            boolean available = status.stage() == Stage.AVAILABLE && status.failure() == Failure.NONE
                    && !status.offerId().equals(ShipTravelNetwork.NO_OFFER);
            boolean denied = status.stage() == Stage.DENIED && status.offerId().equals(ShipTravelNetwork.NO_OFFER);
            if (!available && !denied) return false;
        }
        awaitingAcceptance = false;
        availability = status;
        nextProbe = clientTick + DENIED_RETRY_TICKS;
        return true;
    }

    void forget() {
        request = null;
        availability = null;
        awaitingAcceptance = false;
    }

    private boolean currentOffer() {
        return availability != null && availability.requestId().equals(request);
    }
}
