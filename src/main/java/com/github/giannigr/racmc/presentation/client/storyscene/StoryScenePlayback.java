package com.github.giannigr.racmc.presentation.client.storyscene;

import com.github.giannigr.racmc.games.rac1.asset.storyscene.StorySceneDescriptor;
import java.util.function.Supplier;

/** Source-rate clock and temporary mix for one screen. Unfocused intervals never enter scene time. */
final class StoryScenePlayback {
    private long anchor, elapsed;
    private int hz, firstTick, endTick;
    private boolean focused = true;
    private boolean started;
    private boolean closed;
    private StorySceneAudio mix;

    boolean canStart() { return !started && !closed && focused; }
    boolean started() { return started; }
    boolean focused() { return focused; }

    void acquireAudio(Supplier<StorySceneAudio> acquire) {
        if (mix == null && !closed) mix = acquire.get();
    }

    boolean audioCurrent() { return mix == null || mix.current(); }

    void admit(StorySceneVoice narration) { mix.admit(narration); }

    void start(long now, StorySceneDescriptor descriptor, int speechStart) {
        if (!canStart()) throw new IllegalStateException("Story scene is not ready to start");
        anchor = now;
        this.hz = descriptor.ticksPerSecond();
        firstTick = Math.min(0, speechStart);
        this.endTick = descriptor.endTick();
        started = true;
    }

    boolean focus(boolean focused, long now) {
        if (closed || focused == this.focused) return false;
        if (started && this.focused) elapsed += Math.max(0, now - anchor);
        anchor = now;
        this.focused = focused;
        return true;
    }

    int tick(long now) {
        if (closed) return endTick;
        if (!started) return 0;
        long running = elapsed + (focused ? Math.max(0, now - anchor) : 0);
        long seconds = running / 1_000_000_000L;
        long remainder = running % 1_000_000_000L;
        return (int) Math.min(endTick, firstTick + seconds * hz + remainder * hz / 1_000_000_000L);
    }

    boolean finished(int tick) { return tick >= endTick; }

    void close() {
        if (closed) return;
        closed = true;
        if (mix != null) {
            mix.close();
            mix = null;
        }
    }
}
