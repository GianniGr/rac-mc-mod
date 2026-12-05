package com.github.giannigr.racmc.presentation.client.shipmap;

import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.BlastOff;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Failure;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Presentation;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Probe;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Seat;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Stage;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Status;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/** Availability and one deliberate confirmation for the current map/pilot. */
final class GalacticMapRoute {
    private static final int RESPONSE_TICKS = 100;
    private static final int DENIED_RETRY_TICKS = 40;
    private final Seat seat;
    private @Nullable ResourceLocation destination;
    private UUID request;
    private Status availability;
    private long nextProbe;
    private boolean awaitingAcceptance;

    GalacticMapRoute(Seat seat) {
        this.seat = seat;
    }

    static @Nullable ResourceLocation destination(int mapId) {
        return switch (mapId) {
            case 1 -> ShipTravelNetwork.NOVALIS;
            case 2 -> ShipTravelNetwork.ARIDIA;
            case 3 -> ShipTravelNetwork.KERWAN;
            case 5 -> ShipTravelNetwork.RILGAR;
            default -> null;
        };
    }

    void view(@Nullable ResourceLocation selected) {
        if (Objects.equals(selected, destination)) return;
        forget();
        destination = selected;
        nextProbe = 0;
    }

    Probe probe(long clientTick, long serverTimeEstimate) {
        if (destination == null || awaitingAcceptance || clientTick < nextProbe || available(serverTimeEstimate)) {
            return null;
        }
        request = UUID.randomUUID();
        nextProbe = clientTick + RESPONSE_TICKS;
        return new Probe(seat, destination, request);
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
        return new BlastOff(seat, destination, request, availability.offerId());
    }

    Status pendingOffer() {
        return awaitingAcceptance ? availability : null;
    }

    @Nullable Presentation abandon() {
        if (!ShipTravelNetwork.usesAsyncArrival(destination) || request == null
                || (currentOffer() && availability.stage() != Stage.AVAILABLE)) return null;
        UUID offer = currentOffer() ? availability.offerId() : ShipTravelNetwork.NO_OFFER;
        return new Presentation(seat, destination, request, offer, false);
    }

    boolean responseTimedOut(long clientTick) {
        return awaitingAcceptance && clientTick >= nextProbe;
    }

    boolean receive(Status status, long clientTick) {
        if (!status.requestId().equals(request) || !seat.equals(status.seat())
                || !status.route().equals(destination)) return false;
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
