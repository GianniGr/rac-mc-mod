package com.github.giannigr.racmc.client.novalis;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class NovalisLevelLoadTest {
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
            load.start(level, 1, () -> fail("Failed visits must not retry every frame"));
            assertNull(load.poll(level, 1));
            load.start(level, 2, () -> "new media");
            assertEquals("new media", await(load, level, 2));
        }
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
