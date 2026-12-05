package com.github.giannigr.racmc.gameplay.gold;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class Rac1GoldBoltTransactionTest {
    @Test
    void vetoAndIndependentPreflightReplacementNeverCallMutationOrCredit() {
        var live = new Object();
        var replacement = new Object();
        var world = new AtomicReference<>(live);
        assertNull(Rac1GoldBoltBlockEntity.attempt(() -> false, () -> fail("veto must stop preflight"),
                () -> fail("veto must stop mutation")));
        assertNull(Rac1GoldBoltBlockEntity.attempt(() -> {
            world.set(replacement);
            return true;
        }, () -> world.get() == live, () -> fail("preflight replacement must not be mutated")));
        assertSame(replacement, world.get());
    }

    @Test
    void declinedOrThrowingMutationWithExactBoltStillPresentIsNeverAccepted() {
        var declined = Rac1GoldBoltBlockEntity.mutate(() -> false, () -> true);
        assertFalse(declined.removed());
        assertFalse(declined.notified());
        assertNull(declined.failure());

        var error = new IllegalStateException("before write");
        var failed = Rac1GoldBoltBlockEntity.mutate(() -> { throw error; }, () -> true);
        assertFalse(failed.removed());
        assertSame(error, failed.failure());
    }

    @Test
    void callbackReplacingTheBoltAfterWriteDoesNotStealTheReservedWinnerOrMutateReplacement() {
        var state = new Rac1GoldBoltProgress();
        var live = new Object();
        var replacement = new Object();
        var world = new AtomicReference<>(live);
        var bolt = UUID.randomUUID();
        var winner = UUID.randomUUID();
        var reentrant = UUID.randomUUID();
        var error = new IllegalStateException("after write");

        try (var claim = state.reserve(bolt)) {
            var removed = Rac1GoldBoltBlockEntity.attempt(() -> true, () -> world.get() == live,
                    () -> Rac1GoldBoltBlockEntity.mutate(() -> {
                        world.set(replacement);
                        assertNull(state.reserve(bolt));
                        throw error;
                    }, () -> world.get() == live));
            assertNotNull(removed);
            assertTrue(removed.removed());
            assertFalse(removed.notified());
            assertSame(error, removed.failure());
            assertTrue(claim.commit(winner));
            assertFalse(claim.commit(reentrant));
        }
        assertSame(replacement, world.get());
        assertEquals(1, state.count(winner));
        assertEquals(0, state.count(reentrant));
    }

    @Test
    void sameTickCallbackCanAcceptAnotherCollectorButCannotConsumeForPendingProfile() {
        var ledger = new Rac1GoldBoltProgress();
        var firstPlacement = UUID.randomUUID();
        var secondPlacement = UUID.randomUUID();
        var firstPlayer = UUID.randomUUID();
        var otherPlayer = UUID.randomUUID();

        try (var first = ledger.reserve(firstPlacement); var collector = ledger.reserveCollector(firstPlayer)) {
            assertNotNull(collector);
            var removed = Rac1GoldBoltBlockEntity.mutate(() -> {
                try (var second = ledger.reserve(secondPlacement)) {
                    assertNull(ledger.reserveCollector(firstPlayer));
                    assertFalse(ledger.consumed(secondPlacement)); // without another eligible actor it waits
                    try (var alternative = ledger.reserveCollector(otherPlayer)) {
                        assertNotNull(alternative);
                        assertTrue(second.commit(otherPlayer));
                    }
                }
                return true;
            }, () -> false);
            assertTrue(removed.removed());
            assertTrue(first.commit(firstPlayer));
        }
        assertEquals(1, ledger.count(firstPlayer));
        assertEquals(1, ledger.count(otherPlayer));
    }

    @Test
    void vetoReleasesCollectorAndClosingOldReservationCannotReleaseAnotherAttempt() {
        var ledger = new Rac1GoldBoltProgress();
        var player = UUID.randomUUID();
        var vetoed = ledger.reserveCollector(player);
        try (vetoed) {
            assertNull(Rac1GoldBoltBlockEntity.attempt(() -> false, () -> fail("veto must stop recheck"),
                    () -> fail("veto must stop removal")));
        }
        try (var next = ledger.reserveCollector(player)) {
            assertNotNull(next);
            vetoed.close();
            assertNull(ledger.reserveCollector(player));
        }
        assertEquals(0, ledger.count(player));
    }
}
