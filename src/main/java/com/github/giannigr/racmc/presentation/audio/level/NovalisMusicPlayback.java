package com.github.giannigr.racmc.presentation.audio.level;

import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import net.minecraft.client.sounds.AudioStream;

/** Music commands on the client thread; the engine owns buffering, pause and category volume. */
final class NovalisMusicPlayback {
    private static final long SECOND = TimeUnit.SECONDS.toNanos(1);
    private static final long RETRY = SECOND;
    private static final long DEBOUNCE = 7 * SECOND;

    interface Voice {
        boolean active();
        boolean started();
        void gain(float gain);
        void stop();
    }

    private final NovalisMusicScore score;
    private final Function<AudioStream, Voice> play;
    private Voice main;
    private Voice stinger;
    private NovalisMusicBox.Request queued;
    private NovalisMusicBox.Request transition;
    private boolean stingerStarted;
    private boolean outgoingStopped;
    private long stingerTime;
    private long mainAttempt;
    private long retryAt;
    private long stingerAllowedAt;
    private int track;
    private boolean startPart;

    NovalisMusicPlayback(NovalisMusicScore score, Function<AudioStream, Voice> play, int track, boolean startPart) {
        this.score = score;
        this.play = play;
        this.track = track;
        this.startPart = startPart;
    }

    void tick(long now, NovalisMusicRoute.Sample sample) {
        if (sample.relocated()) {
            queued = null;
            clearTransition();
            if (main == null) startPart = false;
            else main.gain(1);
            return;
        }
        if (sample.request() != null) {
            int target = transition == null ? track : transition.track();
            queued = sample.request().track() == target ? null : sample.request();
        }
        if (transition != null) {
            advanceTransition(now);
            return;
        }
        if (!ensureMain(now) || queued == null || now < stingerAllowedAt) return;

        transition = queued;
        queued = null;
        stinger = play.apply(score.stinger(transition.stinger()));
        stingerTime = now;
    }

    private boolean ensureMain(long now) {
        if (main != null && (!main.active() || (!main.started() && now - mainAttempt >= SECOND))) {
            stopMain();
            retryAt = now + RETRY;
        }
        if (main == null && now >= retryAt) {
            main = play.apply(score.main(track, startPart));
            mainAttempt = now;
        }
        if (audible(main)) {
            startPart = false;
            return true;
        }
        return false;
    }

    private void advanceTransition(long now) {
        if (!stingerStarted) {
            if (audible(stinger)) {
                stingerStarted = true;
                stingerTime = now;
                stingerAllowedAt = now + DEBOUNCE;
            } else if (!stinger.active() || now - stingerTime >= SECOND) {
                // A failed allocation never fades the playing program or replays a request.
                clearTransition();
            }
            return;
        }

        long length = score.stingerSamples(transition.stinger()) * SECOND / NovalisVag.RATE;
        long quarter = length / 4;
        long elapsed = now - stingerTime;
        if (!stinger.active()) elapsed = length;
        if (elapsed < quarter) {
            if (main != null) main.gain(1 - (float) elapsed / quarter);
            return;
        }
        if (!outgoingStopped) {
            stopMain();
            outgoingStopped = true;
        }
        if (elapsed >= length - quarter) {
            if (track != transition.track()) {
                track = transition.track();
                startPart = true;
            }
            ensureMain(now);
        }
        if (elapsed >= length) clearTransition();
    }

    int currentTrack() {
        return track;
    }

    boolean needsStartPart() {
        return startPart && !audible(main);
    }

    boolean audible() {
        return audible(main) || audible(stinger);
    }

    boolean reserved() {
        return main != null && main.active() || stinger != null && stinger.active();
    }

    private static boolean audible(Voice sound) {
        return sound != null && sound.started() && sound.active();
    }

    private void stopMain() {
        if (main != null) {
            main.stop();
            main = null;
        }
    }

    private void clearTransition() {
        if (stinger != null) stinger.stop();
        stinger = null;
        stingerStarted = false;
        outgoingStopped = false;
        transition = null;
    }

    void suspend() {
        startPart = needsStartPart();
        stopMain();
        clearTransition();
        queued = null;
    }
}
