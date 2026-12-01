package com.github.giannigr.racmc.client.gold;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class Rac1GoldBoltPlaybackTest {
    @Test
    void exposesCountOnlyAfterCompleteSnapshotWithoutDoubleCounting() {
        var view = new Rac1GoldBoltPlayback();
        var owned = UUID.randomUUID();
        assertTrue(view.trustedCount().isEmpty());
        view.snapshot(List.of(owned), false);
        assertTrue(view.trustedCount().isEmpty());
        view.snapshot(List.of(owned), true);
        assertEquals(OptionalLong.of(1), view.trustedCount());
        assertFalse(view.accepted(owned, true, 0, 0));
        assertEquals(OptionalLong.of(1), view.trustedCount());
        view.disconnect();
        assertTrue(view.trustedCount().isEmpty());
        view.snapshot(List.of(), true);
        assertEquals(OptionalLong.of(0), view.trustedCount());
    }

    @Test
    void snapshotIsQuietAndReplayDoesNotStartTrack() {
        var view = new Rac1GoldBoltPlayback();
        var alreadyOwned = UUID.randomUUID();
        var available = UUID.randomUUID();
        view.snapshot(List.of(alreadyOwned), false);
        assertFalse(view.visible(available));
        view.snapshot(List.of(), true);
        assertTrue(view.visible(available));
        assertFalse(view.visible(alreadyOwned));
        assertFalse(view.accepted(alreadyOwned, true, 5.63f, 10));
        assertFalse(view.banner(10));
        assertFalse(view.complete(10_000_000_010L));
    }

    @Test
    void firstTrackWinsAndAnOverlapHasNativeFeedbackWithoutAQueue() {
        var view = new Rac1GoldBoltPlayback();
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();
        view.snapshot(List.of(), true);
        assertTrue(view.accepted(first, true, 5.63f, 10));
        assertFalse(view.visible(first));
        assertFalse(view.accepted(first, true, 5.63f, 20));
        assertFalse(view.banner(20));
        assertFalse(view.accepted(second, true, 5.63f, 1_000_000_010L));
        assertFalse(view.visible(second));
        assertTrue(view.banner(1_000_000_010L));
        assertEquals(3.0f, view.time(3_000_000_010L));
        assertFalse(view.complete(3_000_000_010L));
        assertFalse(view.banner(3_000_000_010L));
        assertTrue(view.complete(5_640_000_010L));
        assertTrue(view.banner(5_640_000_010L));
        assertFalse(view.complete(5_640_000_011L));
        assertFalse(view.complete(10_000_000_010L));
    }

    @Test
    void missingArtUsesOneBannerAndOldContextsHaveNoPresentation() {
        var view = new Rac1GoldBoltPlayback();
        var missing = UUID.randomUUID();
        var movedAway = UUID.randomUUID();
        view.snapshot(List.of(), true);
        assertFalse(view.accepted(movedAway, false, 5.63f, 10));
        assertFalse(view.visible(movedAway));
        assertFalse(view.banner(10));
        assertFalse(view.accepted(missing, true, 0, 10));
        assertTrue(view.banner(10));
        assertFalse(view.accepted(missing, true, 0, 1_000_000_010L));
        assertFalse(view.banner(2_000_000_010L));
    }

    @Test
    void contextCancellationIsQuietAndOnlyDisconnectClearsOwnership() {
        var view = new Rac1GoldBoltPlayback();
        var id = UUID.randomUUID();
        view.snapshot(List.of(), true);
        assertTrue(view.accepted(id, true, 5.63f, 10));
        view.cancel(); // actor/world/death/resource change
        assertFalse(view.complete(10_000_000_010L));
        assertFalse(view.banner(10_000_000_010L));
        assertFalse(view.visible(id));
        view.disconnect();
        view.snapshot(List.of(id), true);
        assertFalse(view.visible(id));
        assertFalse(view.complete(20_000_000_010L));
        assertFalse(view.banner(20_000_000_010L));
        view.disconnect();
        view.snapshot(List.of(), true);
        assertTrue(view.visible(id));
    }
}
