package com.github.giannigr.racmc.presentation.client.helga;

import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Decision;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Offer;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Result;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Status;
import java.util.UUID;

/** Client state for one immutable offer; server results stay correlated to its single decision. */
final class HelgaReview {
    private final Offer offer;
    private boolean rendered;
    private boolean submitted;
    private boolean closed;
    private Status result;

    HelgaReview(Offer offer) { this.offer = offer; }

    boolean matches(UUID token) { return offer.token().equals(token); }
    Status status() { return result == null ? offer.status() : result; }
    boolean waiting() { return submitted && result == null; }
    boolean finished() { return result != null; }
    void rendered(boolean visible) { rendered = visible; }

    boolean canConfirm(long now) {
        return rendered && !closed && !submitted && result == null && offer.status() == Status.OFFERED
                && now < offer.expiresAt();
    }

    Decision confirm(long now) {
        if (!canConfirm(now)) return null;
        submitted = true;
        return new Decision(offer.token(), true);
    }

    boolean receive(Result packet) {
        var status = packet.status();
        if (closed || result != null || !matches(packet.token()) || status == Status.CANCELLED || status == Status.OFFERED
                || (!submitted && status != Status.INVALID_SESSION && status != Status.EXPIRED)) return false;
        result = status;
        return true;
    }

    void expire(long now) {
        // A confirm sent near expiry can still have committed before its receipt gets here.
        if (!submitted && result == null && now >= offer.expiresAt()) result = Status.EXPIRED;
    }

    Decision close() {
        if (closed) return null;
        closed = true;
        if (submitted || result != null) return null;
        return new Decision(offer.token(), false);
    }
}
