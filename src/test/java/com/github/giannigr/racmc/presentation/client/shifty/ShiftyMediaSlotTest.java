package com.github.giannigr.racmc.presentation.client.shifty;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ShiftyMediaSlotTest {
    private final ArrayDeque<Runnable> jobs = new ArrayDeque<>();
    private final List<String> uploaded = new ArrayList<>();
    private final List<String> released = new ArrayList<>();
    private final List<Throwable> failures = new ArrayList<>();
    private final ShiftyMediaSlot<String, String> slot = new ShiftyMediaSlot<>(
            jobs::add, selection -> {
                if (selection.discKey().equals("unavailable")) throw new IllegalStateException("Media unavailable");
                return selection.discKey();
            }, decoded -> {
                uploaded.add(decoded);
                return decoded;
            }, released::add, failures::add);

    @Test
    void mediaChangeAndReloadDropReadyTexturesBeforeReplacement() {
        var pal = selection("PAL", 1, 0);
        assertNull(slot.update(pal, false));
        assertEquals(0, jobs.size());
        assertNull(slot.update(pal, true));
        jobs.remove().run();
        assertNull(slot.update(pal, false));
        assertEquals(List.of(), uploaded);
        assertEquals("PAL", slot.update(selection("PAL", 1, 0), true));

        var ntsc = selection("NTSC-U", 2, 0);
        assertNull(slot.update(ntsc, true));
        assertEquals(List.of("PAL"), released);
        jobs.remove().run();
        assertEquals("NTSC-U", slot.update(ntsc, true));
        assertNull(slot.update(selection("NTSC-U", 2, 1), false));
        assertEquals(List.of("PAL", "NTSC-U"), released);
        assertEquals(List.of("PAL", "NTSC-U"), uploaded);
        assertEquals(0, jobs.size());
    }

    @Test
    void revokedInFlightResultCannotPublishAfterSelectionReturns() {
        assertNull(slot.update(selection("PAL", 1, 0), true));
        assertNull(slot.update(null, false));
        assertNull(slot.update(selection("NTSC-U", 2, 0), true));
        assertNull(slot.update(selection("PAL", 1, 0), true));
        assertEquals(1, jobs.size());
        jobs.remove().run();
        assertNull(slot.update(selection("PAL", 1, 0), true));
        assertEquals(List.of(), uploaded);
        assertEquals(1, jobs.size());
        jobs.remove().run();
        assertEquals("PAL", slot.update(selection("PAL", 1, 0), true));
    }

    @Test
    void failedLoadFallsBackWithoutRetryingUntilTheSelectionChanges() {
        var bad = selection("unavailable", 1, 0);
        assertNull(slot.update(bad, true));
        jobs.remove().run();
        assertNull(slot.update(bad, true));
        assertNull(slot.update(bad, true));
        assertEquals(1, failures.size());
        assertEquals(0, jobs.size());
        assertEquals(List.of(), uploaded);

        var pal = selection("PAL", 2, 0);
        assertNull(slot.update(pal, true));
        jobs.remove().run();
        assertEquals("PAL", slot.update(pal, true));
        assertNull(slot.update(null, false));
        assertEquals(List.of("PAL"), released);
    }

    private static ShiftyMediaSlot.Selection selection(String key, long media, long resources) {
        return new ShiftyMediaSlot.Selection(Path.of("disc.iso"), key, media, resources);
    }
}
