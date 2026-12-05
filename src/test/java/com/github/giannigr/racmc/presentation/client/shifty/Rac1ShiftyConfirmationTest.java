package com.github.giannigr.racmc.presentation.client.shifty;

import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Action;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Command;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Quote;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Reply;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Status;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Rac1ShiftyConfirmationTest {
    private final UUID token = UUID.randomUUID();
    private final Quote quote = new Quote(UUID.randomUUID(), 150_000, 25, 460);
    private final Rac1ShiftyConfirmation interaction = new Rac1ShiftyConfirmation(token);

    @Test void nativeOfferRequiresOneExplicitConfirmationAfterRenderingEvenWithoutAudio() {
        assertNull(interaction.confirm(200));
        requestAndReceiveQuote();
        assertNull(interaction.confirm(200));
        interaction.quoteRendered();
        assertEquals(new Command(token, 2, Action.CONFIRM, quote.id()), interaction.confirm(459));
        assertTrue(interaction.awaitingResult());
        assertNull(interaction.outcome());
        interaction.quoteRendered();
        assertNull(interaction.confirm(459));
    }

    @Test void localExpiryEstimateUsesServerExclusiveQuoteDeadlineWithoutClaimingAReceipt() {
        requestAndReceiveQuote();
        interaction.quoteRendered();
        assertTrue(interaction.canConfirm(459));
        assertFalse(interaction.expired(459));
        assertTrue(interaction.expired(460));
        assertNull(interaction.confirm(460));
        assertNull(interaction.outcome());
    }

    @Test void forgedOrLateReceiptsCannotProduceAnotherPurchasePresentation() {
        requestAndReceiveQuote();
        interaction.quoteRendered();
        var purchased = new Reply(token, 2, Status.PURCHASED, quote);
        assertFalse(interaction.receive(purchased));
        interaction.confirm(459);
        assertFalse(interaction.receive(new Reply(UUID.randomUUID(), 2, Status.PURCHASED, quote)));
        assertFalse(interaction.receive(new Reply(token, 1, Status.PURCHASED, quote)));
        var otherQuote = new Quote(UUID.randomUUID(), 150_000, 25, 460);
        assertFalse(interaction.receive(new Reply(token, 2, Status.PURCHASED, otherQuote)));
        assertTrue(interaction.receive(purchased));
        assertEquals(Status.PURCHASED, interaction.outcome());
        assertEquals(new Command(token, 3, Action.CLOSE, null), interaction.finishServerSession());
        assertFalse(interaction.receive(purchased));
        assertNull(interaction.finishServerSession());
        assertTrue(interaction.close().isEmpty());
    }

    @Test void cancellationOrdersExactTicketBeforeCloseAndMakesLateDeliveryInert() {
        requestAndReceiveQuote();
        interaction.quoteRendered();
        interaction.confirm(459);
        assertEquals(List.of(new Command(token, 3, Action.CANCEL_QUOTE, quote.id()),
                new Command(token, 4, Action.CLOSE, null)), interaction.close());
        assertTrue(interaction.close().isEmpty());
        assertFalse(interaction.receive(new Reply(token, 2, Status.PURCHASED, quote)));
    }

    @Test void leavingBeforeQuoteDeliveryClosesWithoutGuessingAnOpaqueQuoteId() {
        interaction.requestQuote();
        assertEquals(List.of(new Command(token, 2, Action.CLOSE, null)), interaction.close());
        assertTrue(interaction.close().isEmpty());
        assertFalse(interaction.receive(new Reply(token, 1, Status.QUOTED, quote)));
    }

    @Test void serverInvalidationStopsConfirmationWithoutSendingAnotherClose() {
        requestAndReceiveQuote();
        assertFalse(interaction.receive(new Reply(token, 2, Status.INVALID_SESSION, null)));
        assertTrue(interaction.receive(new Reply(token, 0, Status.INVALID_SESSION, null)));
        assertEquals(Status.INVALID_SESSION, interaction.outcome());
        interaction.quoteRendered();
        assertNull(interaction.confirm(200));
        assertNull(interaction.finishServerSession());
        assertTrue(interaction.close().isEmpty());
    }

    @Test void deniedOfferNeverBecomesPurchasableAndClosesTheIdleServerSession() {
        interaction.requestQuote();
        assertTrue(interaction.receive(new Reply(token, 1, Status.INSUFFICIENT, null)));
        assertEquals(Status.INSUFFICIENT, interaction.outcome());
        assertNull(interaction.quote());
        assertNull(interaction.confirm(200));
        assertEquals(new Command(token, 2, Action.CLOSE, null), interaction.finishServerSession());
    }

    private void requestAndReceiveQuote() {
        assertEquals(new Command(token, 1, Action.QUOTE, null), interaction.requestQuote());
        assertNull(interaction.requestQuote());
        assertTrue(interaction.receive(new Reply(token, 1, Status.QUOTED, quote)));
    }
}
