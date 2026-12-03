package com.github.giannigr.racmc.client.storyscene;

/** Source-rate wall clock, shared by presentation and the initial speech seek. */
final class StoryScenePlayback {
    private final long start;
    private final int hz, firstTick, endTick;
    private boolean closed;

    StoryScenePlayback(long now, int hz, int speechStart, int endTick) {
        start = now;
        this.hz = hz;
        firstTick = Math.min(0, speechStart);
        this.endTick = endTick;
    }

    int tick(long now) {
        if (closed) return endTick;
        long elapsed = Math.max(0, now - start);
        long seconds = elapsed / 1_000_000_000L;
        long remainder = elapsed % 1_000_000_000L;
        return (int) Math.min(endTick, firstTick + seconds * hz + remainder * hz / 1_000_000_000L);
    }

    boolean finished(int tick) { return tick >= endTick; }

    void close() { closed = true; }
}
