package com.github.giannigr.racmc.presentation.client.shiptravel;

import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Failure;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Presentation;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Stage;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Status;
import net.minecraft.resources.ResourceLocation;

/** Tracks the accepted trip from the first shot through the authoritative handoff. */
final class ShipTravelProgress {
    private final Status accepted;
    private boolean finalBlack;
    private Stage terminal;

    ShipTravelProgress(Status accepted) {
        this.accepted = accepted;
    }

    boolean finalBlack() { return finalBlack; }
    boolean arrived() { return terminal == Stage.ARRIVED; }
    ResourceLocation route() { return accepted.route(); }

    Presentation complete() {
        if (finalBlack || terminal != null) return null;
        finalBlack = true;
        return reply(true);
    }

    Presentation abort() {
        if (terminal != null) return null;
        terminal = Stage.CANCELLED;
        return reply(false);
    }

    boolean receive(Status status) {
        if (terminal != null || !accepted.seat().equals(status.seat()) || !accepted.route().equals(status.route())
                || !accepted.requestId().equals(status.requestId()) || !accepted.offerId().equals(status.offerId())
                || status.serverTick() < accepted.serverTick()) return false;
        if (status.stage() == Stage.ARRIVED) {
            long elapsed = status.serverTick() - accepted.serverTick();
            if (!finalBlack || status.failure() != Failure.NONE || elapsed < ShipTravelNetwork.MIN_TRAVEL_TICKS
                    || elapsed >= ShipTravelNetwork.MAX_TRAVEL_TICKS) return false;
        } else if (status.stage() != Stage.CANCELLED) {
            return false;
        }
        terminal = status.stage();
        return true;
    }

    private Presentation reply(boolean complete) {
        return new Presentation(accepted.seat(), accepted.route(), accepted.requestId(), accepted.offerId(), complete);
    }
}
