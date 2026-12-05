package com.github.giannigr.racmc.gameplay.ship.travel;

import java.util.UUID;
import net.minecraft.resources.ResourceLocation;

/** The offer clock belongs to the server. Completion is latched, never executed by a message. */
final class ShipTravelOffer {
    enum Phase { PREPARING, OFFERED, ACCEPTED, COMMITTING, CLOSED }
    enum Tick { WAIT, EXPIRE, COMMIT }

    final ShipTravelNetwork.Probe request;
    final UUID id = UUID.randomUUID();
    private Phase phase = Phase.PREPARING;
    private long since;
    private boolean presentationComplete;

    ShipTravelOffer(ShipTravelNetwork.Probe request) {
        this.request = request;
    }

    Phase phase() { return phase; }

    boolean matchesRequest(ShipTravelNetwork.Seat seat, ResourceLocation route, UUID requestId) {
        return request.seat().equals(seat) && request.route().equals(route) && request.requestId().equals(requestId);
    }

    boolean matches(ShipTravelNetwork.Seat seat, ResourceLocation route, UUID requestId, UUID offerId) {
        return matchesRequest(seat, route, requestId) && id.equals(offerId);
    }

    void publish(long tick) {
        phase = Phase.OFFERED;
        since = tick;
    }

    boolean accept(long tick) {
        if (phase != Phase.OFFERED || onTick(tick) == Tick.EXPIRE) return false;
        phase = Phase.ACCEPTED;
        since = tick;
        return true;
    }

    void completePresentation() {
        if (phase == Phase.ACCEPTED) presentationComplete = true;
    }

    Tick onTick(long now) {
        long age = now - since;
        if (phase == Phase.OFFERED && (age < 0 || age >= ShipTravelNetwork.OFFER_TICKS)) return Tick.EXPIRE;
        if (phase != Phase.ACCEPTED) return Tick.WAIT;
        if (age < 0 || age >= ShipTravelNetwork.MAX_TRAVEL_TICKS) return Tick.EXPIRE;
        return presentationComplete && age >= ShipTravelNetwork.MIN_TRAVEL_TICKS ? Tick.COMMIT : Tick.WAIT;
    }

    boolean beginCommit(long tick) {
        if (onTick(tick) != Tick.COMMIT) return false;
        phase = Phase.COMMITTING;
        return true;
    }

    void close() {
        phase = Phase.CLOSED;
    }
}
