package com.github.giannigr.racmc.presentation.client.shiptravel;

import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.presentation.level.NovalisLevelDisplay;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldRoom;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Failure;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Seat;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Stage;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Status;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class ShipTravelProgressTest {
    private static final long ACCEPTED_TICK = 100;
    private final Seat seat = new Seat(12, UUID.randomUUID(), 3);
    private final UUID request = UUID.randomUUID();
    private final UUID offer = UUID.randomUUID();
    private final ShipTravelProgress trip = new ShipTravelProgress(
            status(Stage.ACCEPTED, Failure.NONE, ACCEPTED_TICK, offer));

    @ParameterizedTest
    @ValueSource(ints = {50, 60})
    void acceptedFlightKeepsPlayingAndHandsOffWhileUnfocused(int sourceHz) {
        assertTrue(ShipTravelScreen.focusAllowsPlayback(true, null));
        assertFalse(ShipTravelScreen.focusAllowsPlayback(false, null), "The standalone preview still requires focus");

        assertTrue(ShipTravelScreen.focusAllowsPlayback(false, trip), "Focus may leave before the first shot");
        var clock = new ShipTravelClock(sourceHz, new int[]{238, 278, 218, 238, 148}, new int[]{0, 1, 4});
        List<Integer> cues = new ArrayList<>();
        ShipTravelClock.TickListener cue = (variant, tick) -> {
            if (tick == 1) cues.add(variant);
        };
        var frame = clock.advance(0, cue);
        assertEquals(1, frame.black());
        assertFalse(clock.finished(), "The initial black frame cannot acknowledge completion");
        for (long now = 100_000_000L; now <= 14_000_000_000L && !clock.finished(); now += 100_000_000L) {
            assertTrue(ShipTravelScreen.focusAllowsPlayback(false, trip));
            frame = clock.advance(now, cue);
        }
        assertTrue(clock.finished());
        assertEquals(4, frame.variant());
        assertEquals(1, frame.black());
        assertEquals(List.of(0, 1, 4), cues);
        assertTrue(trip.complete().complete());

        assertTrue(ShipTravelScreen.focusAllowsPlayback(false, trip), "Both native loading screens must keep black");
        assertTrue(trip.receive(status(Stage.ARRIVED, Failure.NONE, ACCEPTED_TICK + 280, offer)));
        assertTrue(ShipTravelScreen.focusAllowsPlayback(false, trip), "The arrival reveal can finish in the background");
        assertNull(trip.complete());
        assertNull(trip.abort());
    }

    @Test
    void handoffRequiresFinalBlackThenMatchingAuthoritativeArrival() {
        long earliest = ACCEPTED_TICK + ShipTravelNetwork.MIN_TRAVEL_TICKS;
        assertFalse(trip.receive(status(Stage.ARRIVED, Failure.NONE, earliest, offer)));
        var completed = trip.complete();
        assertTrue(completed.complete());
        assertEquals(request, completed.requestId());
        assertEquals(offer, completed.offerId());
        assertNull(trip.complete());
        assertFalse(trip.arrived());
        assertFalse(trip.receive(status(Stage.ARRIVED, Failure.NONE, earliest, UUID.randomUUID())));
        assertFalse(trip.receive(status(Stage.ARRIVED, Failure.NONE, earliest - 1, offer)));
        assertFalse(trip.receive(status(Stage.ARRIVED, Failure.NONE,
                ACCEPTED_TICK + ShipTravelNetwork.MAX_TRAVEL_TICKS, offer)));
        assertTrue(trip.receive(status(Stage.ARRIVED, Failure.NONE, earliest, offer)));
        assertTrue(trip.arrived());
        assertNull(trip.abort());
        assertFalse(trip.receive(status(Stage.CANCELLED, Failure.CLIENT_ABORT, earliest + 1, offer)));
    }

    @Test
    void revealTargetsOnlyTheExteriorAndWaitsForTerrainAndAnOpaqueFrame() {
        var aridia = AridiaLevel.KEY;
        assertTrue(ShipTravelScreen.isArrivalDimension(ShipTravelNetwork.ARIDIA, aridia));
        assertFalse(ShipTravelScreen.isArrivalDimension(ShipTravelNetwork.ARIDIA, NovalisLevel.LEVEL));
        assertFalse(ShipTravelScreen.isArrivalDimension(ShipTravelNetwork.NOVALIS, aridia));
        assertTrue(ShipTravelScreen.isArrivalDimension(ShipTravelNetwork.NOVALIS, NovalisLevel.LEVEL));
        assertFalse(ShipTravelScreen.isArrivalDimension(ShipTravelNetwork.NOVALIS, NovalisGoldRoom.LEVEL));
        assertFalse(ShipTravelScreen.isArrivalDimension(ShipTravelNetwork.NOVALIS, Level.OVERWORLD));
        assertFalse(ShipTravelScreen.isArrivalDimension(ShipTravelNetwork.KERWAN, NovalisLevel.LEVEL));
        assertTrue(ShipTravelScreen.isArrivalDimension(ShipTravelNetwork.KERWAN,
                com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel.LEVEL));
        assertTrue(ShipTravelScreen.isArrivalDimension(ShipTravelNetwork.RILGAR, RilgarRaceCourse.LEVEL));
        assertFalse(ShipTravelScreen.isArrivalDimension(ShipTravelNetwork.RILGAR, NovalisLevel.LEVEL));
        assertFalse(ShipTravelScreen.isArrivalDimension(ShipTravelNetwork.KERWAN, RilgarRaceCourse.LEVEL));
        var rilgarUnavailable = (net.minecraft.network.chat.contents.TranslatableContents)
                ShipTravelScreen.flightMessage(ShipTravelNetwork.RILGAR, "unavailable").getContents();
        assertEquals("screen.racmc.ship_travel.rilgar_unavailable", rilgarUnavailable.getKey());
        var ready = NovalisLevelDisplay.Status.READY;
        assertFalse(ShipTravelScreen.canReveal(false, true, true, ready));
        assertFalse(ShipTravelScreen.canReveal(true, false, true, ready));
        assertFalse(ShipTravelScreen.canReveal(true, true, false, ready));
        for (var status : NovalisLevelDisplay.Status.values()) {
            assertEquals(status == ready, ShipTravelScreen.canReveal(true, true, true, status));
        }
    }

    @Test
    void localFailureCanAbortEvenAfterBlackWhileServerCancellationEndsTheAttempt() {
        assertNotNull(trip.complete());
        assertFalse(trip.abort().complete());
        assertNull(trip.abort());
        assertFalse(trip.receive(status(Stage.ARRIVED, Failure.NONE,
                ACCEPTED_TICK + ShipTravelNetwork.MIN_TRAVEL_TICKS, offer)));

        var denied = new ShipTravelProgress(status(Stage.ACCEPTED, Failure.NONE, ACCEPTED_TICK, offer));
        assertTrue(denied.receive(status(Stage.CANCELLED, Failure.TRANSFER_DENIED, ACCEPTED_TICK + 1, offer)));
        assertFalse(denied.arrived());
        assertNull(denied.complete());
        assertNull(denied.abort());
    }

    private Status status(Stage stage, Failure failure, long tick, UUID offerId) {
        return new Status(seat, ShipTravelNetwork.NOVALIS, request, offerId, stage, failure, tick);
    }
}
