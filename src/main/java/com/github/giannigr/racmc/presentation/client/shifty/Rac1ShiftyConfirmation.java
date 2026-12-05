package com.github.giannigr.racmc.presentation.client.shifty;

import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Action;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Command;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Quote;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Reply;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Status;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Presentation state and correlation for one buyer's opaque quote and receipt. */
final class Rac1ShiftyConfirmation {
    private enum Phase { NEW, WAITING_FOR_QUOTE, UNRENDERED, OFFERED, SUBMITTED, SETTLED, CLOSED }

    private final UUID token;
    private Phase phase = Phase.NEW;
    private long nextSequence = 1;
    private long expectedSequence;
    private Quote quote;
    private Status outcome;
    private boolean closeSent;

    Rac1ShiftyConfirmation(UUID token) {
        this.token = Objects.requireNonNull(token);
    }

    UUID token() { return token; }
    Quote quote() { return quote; }
    Status outcome() { return outcome; }

    Command requestQuote() {
        if (phase != Phase.NEW) return null;
        phase = Phase.WAITING_FOR_QUOTE;
        return request(Action.QUOTE, null);
    }

    void quoteRendered() {
        if (phase == Phase.UNRENDERED) phase = Phase.OFFERED;
    }

    boolean canConfirm(long serverTickEstimate) {
        return phase == Phase.OFFERED && serverTickEstimate < quote.expiresAtGameTick();
    }

    boolean expired(long serverTickEstimate) {
        return (phase == Phase.UNRENDERED || phase == Phase.OFFERED)
                && serverTickEstimate >= quote.expiresAtGameTick();
    }

    Command confirm(long serverTickEstimate) {
        if (!canConfirm(serverTickEstimate)) return null;
        phase = Phase.SUBMITTED;
        return request(Action.CONFIRM, quote.id());
    }

    boolean awaitingResult() {
        return phase == Phase.SUBMITTED;
    }

    boolean receive(Reply packet) {
        if (!token.equals(packet.token()) || phase == Phase.CLOSED || phase == Phase.SETTLED) return false;
        if (packet.status() == Status.INVALID_SESSION
                && (packet.sequence() == 0 || packet.sequence() == expectedSequence)) {
            outcome = Status.INVALID_SESSION;
            phase = Phase.SETTLED;
            closeSent = true;
            return true;
        }
        if (packet.sequence() != expectedSequence) return false;
        if (phase == Phase.WAITING_FOR_QUOTE && packet.status() == Status.QUOTED) {
            quote = packet.quote();
            phase = Phase.UNRENDERED;
            return true;
        }
        if (phase != Phase.WAITING_FOR_QUOTE && phase != Phase.SUBMITTED) return false;
        if (packet.status() == Status.PURCHASED
                && (phase != Phase.SUBMITTED || !quote.equals(packet.quote()))) return false;
        if (packet.status() == Status.QUOTED || packet.status() == Status.CANCELLED
                || packet.status() == Status.CLOSED || packet.status() == Status.INVALID_SESSION) return false;
        outcome = packet.status();
        phase = Phase.SETTLED;
        return true;
    }

    Command finishServerSession() {
        if (closeSent || phase != Phase.SETTLED) return null;
        closeSent = true;
        return request(Action.CLOSE, null);
    }

    /** Ticket cancellation and then conversation close, at most once even on screen replacement. */
    List<Command> close() {
        if (phase == Phase.CLOSED || closeSent) return List.of();
        List<Command> commands = new ArrayList<>(2);
        if (quote != null && phase != Phase.SETTLED) {
            commands.add(request(Action.CANCEL_QUOTE, quote.id()));
        }
        commands.add(request(Action.CLOSE, null));
        phase = Phase.CLOSED;
        closeSent = true;
        return commands;
    }

    private Command request(Action action, UUID quoteId) {
        expectedSequence = nextSequence++;
        return new Command(token, expectedSequence, action, quoteId);
    }
}
