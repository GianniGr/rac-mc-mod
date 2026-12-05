package com.github.giannigr.racmc.presentation.client.helga;

import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Decision;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Offer;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Result;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Status;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Status.*;
import static org.junit.jupiter.api.Assertions.*;

class HelgaReviewTest {
    private static final long EXPIRY = 500;
    private final UUID token = UUID.randomUUID();

    @Test void onlyVisibleTermsAndIndependentConfirmCanSubmitOnce() {
        var review = review(OFFERED);
        assertNull(review.confirm(EXPIRY - 1));
        assertFalse(review.receive(new Result(token, PURCHASED)));
        review.rendered(true);
        assertEquals(new Decision(token, true), review.confirm(EXPIRY - 1));
        assertNull(review.confirm(EXPIRY - 1));
        assertFalse(review.receive(new Result(UUID.randomUUID(), PURCHASED)));
        review.expire(EXPIRY);
        assertTrue(review.waiting(), "Local expiry must not hide an in-flight receipt");
        assertTrue(review.receive(new Result(token, PURCHASED)));
        assertEquals(PURCHASED, review.status());
        assertFalse(review.receive(new Result(token, INVALID_SESSION)));
        assertNull(review.close());
    }

    @Test void cancelDeniedAndExpiredReviewsCannotSubmit() {
        var denied = review(INSUFFICIENT);
        denied.rendered(true);
        assertNull(denied.confirm(EXPIRY - 1));
        assertEquals(new Decision(token, false), denied.close());
        assertNull(denied.close());

        var expired = review(OFFERED);
        expired.rendered(true);
        assertNull(expired.confirm(EXPIRY));
        expired.expire(EXPIRY);
        assertEquals(EXPIRED, expired.status());
        assertNull(expired.close());

        var replaced = review(OFFERED);
        assertFalse(replaced.receive(new Result(UUID.randomUUID(), INVALID_SESSION)));
        assertTrue(replaced.receive(new Result(token, INVALID_SESSION)));
        replaced.rendered(true);
        assertNull(replaced.confirm(EXPIRY - 1));
    }

    private HelgaReview review(Status status) {
        return new HelgaReview(new Offer(token, 2, UUID.randomUUID(), 1000, 1, EXPIRY, status));
    }
}
