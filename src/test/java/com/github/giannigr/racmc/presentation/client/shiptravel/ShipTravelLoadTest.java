package com.github.giannigr.racmc.presentation.client.shiptravel;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShipTravelLoadTest {
    @TempDir Path temp;

    @Test void metadataCannotAdmitAnUnverifiedSelectionToTheDecoder() throws Exception {
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("media.properties"))) {
            var selection = new ShipTravelLoad.Selection(temp.resolve("missing.iso"), "claimed-key",
                    media.generation());
            AtomicBoolean decoded = new AtomicBoolean();
            try (var job = new ShipTravelLoad<>(media, selection, lease -> {
                decoded.set(true);
                return lease.generation();
            })) {
                assertFalse(selection.current(media));
                ExecutionException denied = assertTimeoutPreemptively(Duration.ofSeconds(5),
                        () -> assertThrows(ExecutionException.class, () -> {
                            while (job.takeReady() == null) Thread.sleep(1);
                        }));
                assertInstanceOf(IOException.class, denied.getCause());
                assertFalse(decoded.get());
                assertNull(job.takeReady());
            }
        }
    }

    @Test void closeDetachesEvenAJobWhichMayAlreadyHaveCompleted() throws Exception {
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("media.properties"))) {
            var selection = new ShipTravelLoad.Selection(temp.resolve("removed.iso"), "claimed-key",
                    media.generation());
            var job = new ShipTravelLoad<>(media, selection, lease -> {
                fail("An unverified selection must never start the decoder");
                return lease.generation();
            });
            job.close();
            job.close();
            assertNull(job.takeReady());
        }
    }
}
