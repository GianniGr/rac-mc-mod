package com.github.giannigr.racmc.client.swingshot;

import com.github.giannigr.racmc.asset.SwingshotMedia;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SwingshotMediaSlotTest {
    @Test void noMediaStartsNothingAndObsoleteImportsNeverPublish() {
        var slot = new SwingshotMediaSlot();
        var old = new SwingshotMediaSlot.Key(Path.of("disc.iso"), "verified", 1, 1);
        var current = new SwingshotMediaSlot.Key(old.path(), old.disc(), 2, 1);
        var first = new CompletableFuture<SwingshotMedia>();
        var second = new CompletableFuture<SwingshotMedia>();
        var result = new SwingshotMedia(null, null, null, null, null, List.of(), List.of());
        assertNull(slot.update(null, () -> fail("without a lease key")));
        assertNull(slot.update(old, () -> first));
        assertNull(slot.update(current, () -> fail("worker slot already occupied")));
        first.complete(result);
        assertNull(slot.update(current, () -> second));
        second.complete(result);
        assertSame(result, slot.update(current, () -> fail("already loaded")));
        assertNull(slot.update(null, () -> fail("revoked")));
    }

    @Test void aMissingRoleDoesNotScheduleAnotherImportForTheSameGeneration() {
        var slot = new SwingshotMediaSlot();
        var key = new SwingshotMediaSlot.Key(Path.of("disc.iso"), "verified", 1, 1);
        var fallback = new SwingshotMedia(null, null, null, null, null, List.of(), List.of("item unavailable"));
        assertNull(slot.update(key, () -> CompletableFuture.completedFuture(fallback)));
        assertSame(fallback, slot.update(key, () -> fail("no automatic retry")));
    }
}
