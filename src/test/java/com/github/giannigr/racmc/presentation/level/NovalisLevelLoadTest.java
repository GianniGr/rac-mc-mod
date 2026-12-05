package com.github.giannigr.racmc.presentation.level;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.presentation.level.NovalisLevelDisplay.Status;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldRoom;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class NovalisLevelLoadTest {
    @Test
    void onlyAnOpaqueDrawPublishesExactVisitReadiness() throws Exception {
        Object level = new String("novalis");
        Object replacement = new String("novalis");
        try (var load = new NovalisLevelLoad<String>()) {
            load.start(level, 10, () -> "prepared");
            load.opaqueDrawn(level, 10);
            assertEquals(Status.PREPARING, load.status(level, 10));
            assertEquals("prepared", await(load, level, 10));
            assertEquals(Status.PREPARING, load.status(level, 10), "CPU completion and upload are not a frame");
            load.opaqueDrawn(replacement, 10);
            load.opaqueDrawn(level, 9);
            assertEquals(Status.PREPARING, load.status(level, 10));
            load.opaqueDrawn(level, 10);
            assertEquals(Status.READY, load.status(level, 10));
            assertEquals(Status.PREPARING, load.status(replacement, 10));
            assertEquals(Status.PREPARING, load.status(level, 11));

            load.invalidate();
            assertEquals(Status.PREPARING, load.status(level, 10), "Reload or logout invalidates the first frame");
            load.start(replacement, 11, () -> "next");
            load.unavailable(replacement, 11);
            load.opaqueDrawn(replacement, 11);
            assertEquals(Status.UNAVAILABLE, load.status(replacement, 11));
            assertNull(load.poll(replacement, 11));
        }
    }

    @Test
    void sameVisitIsDeduplicatedAndResultIsConsumedOnce() throws Exception {
        Object level = new Object();
        try (var load = new NovalisLevelLoad<String>()) {
            load.start(level, 10, () -> "prepared");
            load.start(level, 10, () -> fail("Duplicate preparation"));
            assertNull(load.poll(level, 11));
            assertEquals("prepared", await(load, level, 10));
            assertNull(load.poll(level, 10));
            load.start(level, 10, () -> fail("Already prepared the visit"));
            assertNull(load.poll(level, 10));
        }
    }

    @Test
    void missingProgramReopensTheExactVisitOnceAndRequiresANewOpaqueDraw() throws Exception {
        Object level = new Object();
        try (var load = new NovalisLevelLoad<String>()) {
            load.start(level, 7, () -> "initial");
            assertEquals("initial", await(load, level, 7));
            load.opaqueDrawn(level, 7);
            assertEquals(Status.READY, load.status(level, 7));

            assertTrue(load.programMissing(level, 7), "First missing frame must retire coverage and GPU work");
            assertFalse(load.programMissing(level, 7), "Later missing frames must not retire again");
            assertFalse(load.failed(level, 7));
            assertTrue(load.matches(level, 7), "Tick must not reopen the waiting visit");
            load.start(level, 7, () -> fail("Must wait for the observed program"));
            load.opaqueDrawn(level, 7);
            assertNull(load.poll(level, 7));
            assertEquals(Status.UNAVAILABLE, load.status(level, 7), "Fallback remains visible");

            assertFalse(load.programRestored(new Object(), 7));
            assertFalse(load.programRestored(level, 8));
            assertTrue(load.programRestored(level, 7));
            load.start(level, 7, () -> "recovered");
            assertFalse(load.programRestored(level, 7));
            load.opaqueDrawn(level, 7);
            assertEquals(Status.PREPARING, load.status(level, 7));
            assertEquals("recovered", await(load, level, 7));
            assertEquals(Status.PREPARING, load.status(level, 7), "Prepared art must not hide fallback");
            load.opaqueDrawn(level, 7);
            assertEquals(Status.READY, load.status(level, 7));
        }
    }

    @Test
    void missingProgramDiscardsLateCompletionAndInvalidationClearsTheWait() throws Exception {
        var started = new CountDownLatch(1);
        var allowFinish = new CountDownLatch(1);
        Object level = new Object();
        try (var load = new NovalisLevelLoad<String>()) {
            load.start(level, 7, () -> {
                started.countDown();
                for (;;) {
                    try {
                        assertTrue(allowFinish.await(5, TimeUnit.SECONDS));
                        return "cancelled";
                    } catch (InterruptedException cancelled) {
                        continue;
                    }
                }
            });
            try {
                assertTrue(started.await(5, TimeUnit.SECONDS));
                assertTrue(load.programMissing(level, 7));
                assertNull(load.poll(level, 7));
                load.invalidate();
                assertFalse(load.programRestored(level, 7), "Reload or logout invalidates the wait");
                load.start(level, 7, () -> "fresh after invalidation");
                assertFalse(load.programRestored(level, 7));
            } finally {
                allowFinish.countDown();
            }
            assertEquals("fresh after invalidation", await(load, level, 7));
            assertNull(load.poll(level, 7));
        }
    }

    @Test
    void cancelledWorkerCannotPublishAndOnlyNewestRequestStaysQueued() throws Exception {
        var started = new CountDownLatch(1);
        var allowFinish = new CountDownLatch(1);
        Object first = new String("novalis");
        Object second = new String("novalis");
        try (var load = new NovalisLevelLoad<String>()) {
            load.start(first, 1, () -> {
                started.countDown();
                // A bounded filesystem operation may finish after interruption.
                for (;;) {
                    try {
                        assertTrue(allowFinish.await(5, TimeUnit.SECONDS));
                        return "old";
                    } catch (InterruptedException cancelled) {
                        continue;
                    }
                }
            });
            try {
                assertTrue(started.await(5, TimeUnit.SECONDS));
                assertFalse(load.matches(second, 1));
                for (int generation = 2; generation < 20; generation++) {
                    load.start(second, generation, () -> fail("Obsolete queued request"));
                }
                load.start(second, 20, () -> "new");
                assertNull(load.poll(first, 1));
            } finally {
                allowFinish.countDown();
            }
            assertEquals("new", await(load, second, 20));
            load.invalidate();
            assertFalse(load.matches(second, 20));
            load.start(second, 20, () -> "reloaded");
            assertEquals("reloaded", await(load, second, 20));
        }
    }

    @Test
    void failedRequestRemainsDeduplicatedUntilMediaGenerationChanges() throws Exception {
        Object level = new Object();
        try (var load = new NovalisLevelLoad<String>()) {
            load.start(level, 1, () -> { throw new IllegalStateException(); });
            assertInstanceOf(IllegalStateException.class,
                    assertThrows(ExecutionException.class, () -> await(load, level, 1)).getCause());
            load.unavailable(level, 1); // The render callback latches an observed preparation or draw error.
            assertTrue(load.failed(level, 1));
            assertFalse(load.programMissing(level, 1));
            assertFalse(load.programRestored(level, 1));
            load.start(level, 1, () -> fail("Failed visits must not retry every frame"));
            assertNull(load.poll(level, 1));
            load.start(level, 2, () -> "new media");
            assertEquals("new media", await(load, level, 2));
        }
    }

    @Test
    void repeatedRoomReturnsStayCoveredUntilTheExactExteriorDraw() throws Exception {
        Object connection = new Object();
        Object room = new Object();
        Object lastVisit = new Object();
        var transition = new NovalisReturnPresentation();
        try (var load = new NovalisLevelLoad<String>()) {
            for (int i = 0; i < 32; i++) {
                Object visit = new Object();
                long now = i * 1_000_000_000L;
                transition.observe(connection, room, NovalisGoldRoom.LEVEL, 4, true, now);
                load.invalidate();
                transition.observe(null, null, null, 4, true, now + 1);
                transition.observe(connection, visit, NovalisLevel.LEVEL, 4, true, now + 2);
                load.start(visit, 4, () -> "prepared");
                assertTrue(transition.covers(visit, load.status(visit, 4), now + 2));
                assertEquals("prepared", await(load, visit, 4));
                load.opaqueDrawn(lastVisit, 4);
                load.opaqueDrawn(visit, 3);
                assertTrue(transition.covers(visit, load.status(visit, 4), now + 3));
                load.opaqueDrawn(visit, 4);
                assertFalse(transition.covers(visit, load.status(visit, 4), now + 4));
                assertFalse(transition.covers(visit, Status.PREPARING, now + 5));
                lastVisit = visit;
            }
        }
    }

    @Test
    void aReturnDoesNotCoverAReplacementSelectionViewOrConnection() {
        Object connection = new Object();
        Object room = new Object();
        Object visit = new Object();
        Object replacement = new Object();
        var transition = new NovalisReturnPresentation();
        transition.observe(connection, visit, NovalisLevel.LEVEL, 7, true, 0);
        assertFalse(transition.covers(visit, Status.PREPARING, 1));

        transition.observe(connection, room, NovalisGoldRoom.LEVEL, 7, true, 2);
        transition.observe(connection, visit, NovalisLevel.LEVEL, 8, true, 3);
        assertFalse(transition.covers(visit, Status.PREPARING, 4));

        transition.observe(connection, room, NovalisGoldRoom.LEVEL, 8, true, 5);
        transition.observe(replacement, visit, NovalisLevel.LEVEL, 8, true, 6);
        assertFalse(transition.covers(visit, Status.PREPARING, 7));

        transition.observe(connection, room, NovalisGoldRoom.LEVEL, 8, true, 8);
        transition.observe(connection, visit, NovalisLevel.LEVEL, 8, true, 9);
        transition.observe(connection, replacement, NovalisLevel.LEVEL, 8, true, 10);
        assertFalse(transition.covers(replacement, Status.PREPARING, 11));

        transition.observe(connection, room, NovalisGoldRoom.LEVEL, 8, true, 12);
        transition.observe(connection, visit, NovalisLevel.LEVEL, 8, true, 13);
        assertFalse(transition.covers(visit, Status.UNAVAILABLE, 14));
        transition.observe(connection, room, NovalisGoldRoom.LEVEL, 8, true, 15);
        transition.observe(connection, visit, NovalisLevel.LEVEL, 8, true, 16);
        assertFalse(transition.covers(visit, Status.PREPARING, 16 + TimeUnit.SECONDS.toNanos(15)));

        transition.observe(connection, room, NovalisGoldRoom.LEVEL, 8, true, 17);
        transition.clear(); // Resource reload or logout.
        transition.observe(connection, visit, NovalisLevel.LEVEL, 8, true, 18);
        assertFalse(transition.covers(visit, Status.PREPARING, 19));
    }

    private static String await(NovalisLevelLoad<String> load, Object level, long generation)
            throws ExecutionException, InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            String result = load.poll(level, generation);
            if (result != null) {
                return result;
            }
            TimeUnit.MILLISECONDS.sleep(1);
        }
        return fail("Preparation did not complete");
    }
}
