package com.github.giannigr.racmc.presentation.client.shipmap.media;

import com.github.giannigr.racmc.games.rac1.asset.shipmap.GalacticMapAudio;
import com.github.giannigr.racmc.games.rac1.asset.shipmap.GalacticMapImporter;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** One Screen's client-thread presentation, with preparation on a bounded worker. */
public final class GalacticMapPresentation implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(GalacticMapPresentation.class);
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(1), task -> {
                var thread = new Thread(task, "racmc-galactic-map-media");
                thread.setDaemon(true);
                return thread;
            }, new ThreadPoolExecutor.AbortPolicy());
    private static final int MAX_ACTIVE_SOUNDS = 32;
    public static final int FOOTER_HEIGHT = 42;

    public enum State { LOADING, READY, FAILED, CLOSED }
    public record Destination(int id, String displayName) {}

    private final Minecraft minecraft;
    private final Rac1MediaLease lease;
    private final long generation;
    private final GalacticMapCues cues = new GalacticMapCues();
    private final ArrayDeque<GalacticMapSound> sounds = new ArrayDeque<>();
    private FutureTask<GalacticMapImporter.Prepared> pending;
    private GalacticMapRenderer renderer;
    private GalacticMapAudio audio;
    private List<Destination> destinations = List.of();
    private State state = State.LOADING;

    private GalacticMapPresentation(Minecraft minecraft, Rac1MediaLease lease) {
        this.minecraft = Objects.requireNonNull(minecraft);
        this.lease = Objects.requireNonNull(lease);
        generation = lease.generation();
        if (!lease.isCurrent()) {
            close();
            return;
        }
        String language = minecraft.getLanguageManager().getSelected();
        pending = new FutureTask<>(() -> GalacticMapImporter.read(lease, language));
        try {
            WORKER.execute(pending);
        } catch (RejectedExecutionException busy) {
            fail(busy);
        }
    }

    /** Transfers ownership of the current verified lease to this presentation. */
    public static GalacticMapPresentation prepare(Minecraft minecraft, Rac1MediaLease lease) {
        return new GalacticMapPresentation(minecraft, lease);
    }

    public long generation() { return generation; }

    /** Poll without awaiting. Publication and the first texture upload remain on the client thread. */
    public State state() {
        if (state == State.CLOSED || state == State.FAILED) return state;
        if (!lease.isCurrent()) {
            close();
        } else if (pending != null && pending.isDone()) {
            if (pending.state() == Future.State.SUCCESS) {
                var prepared = pending.resultNow();
                pending = null;
                renderer = new GalacticMapRenderer(prepared.visuals());
                audio = prepared.audio();
                destinations = prepared.visuals().destinations().stream()
                        .map(d -> new Destination(d.id(), d.displayName())).toList();
                state = State.READY;
            } else {
                fail(pending.state() == Future.State.FAILED ? pending.exceptionNow() : null);
            }
        }
        return state;
    }

    public List<Destination> destinations() {
        return state() == State.READY ? destinations : List.of();
    }

    /** The accepted flight owns playback of this clip after the map releases its browse sounds. */
    public Rac1AudioCatalog.Clip blastOffClip() {
        return state() == State.READY ? audio.clips().get(GalacticMapAudio.Cue.BLAST_OFF) : null;
    }

    /** Signals the actual Screen opening. The cue waits for that Screen's first presented frame. */
    public void requestOpen() {
        if (state() != State.CLOSED) cues.requestOpen();
    }

    /** The first valid ID establishes the silent cursor baseline. */
    public void onSelectionChange(int selectedId) {
        if (state() == State.READY && destinations.stream().anyMatch(d -> d.id() == selectedId)) {
            cues.select(selectedId, this::play);
        }
    }

    public void render(GuiGraphics graphics, int width, int height, int selectedId) {
        if (state() != State.READY || width <= 0 || height <= FOOTER_HEIGHT) return;
        try {
            if (renderer.render(graphics, width, height - FOOTER_HEIGHT, selectedId) && lease.isCurrent()) {
                // Render can supply the initial ID even if the caller did not send a cursor event.
                cues.seed(selectedId);
                cues.presented(this::play);
            }
        } catch (RuntimeException failure) {
            fail(failure);
        }
    }

    private void play(GalacticMapAudio.Cue cue) {
        if (!lease.isCurrent()) return;
        var manager = minecraft.getSoundManager();
        sounds.removeIf(sound -> {
            if (manager.isActive(sound)) return false;
            sound.close();
            return true;
        });
        if (sounds.size() >= MAX_ACTIVE_SOUNDS) {
            var oldest = sounds.removeFirst();
            oldest.close();
            manager.stop(oldest);
        }
        var sound = new GalacticMapSound(audio.clips().get(cue));
        sounds.addLast(sound);
        manager.play(sound);
    }

    private void fail(Throwable failure) {
        // Filesystem exceptions may contain a private media path; do not log the exception text.
        LOGGER.warn("Original Galactic Map presentation unavailable ({})",
                failure == null ? "cancelled" : failure.getClass().getSimpleName());
        state = State.FAILED;
        release();
    }

    @Override
    public void close() {
        if (state == State.CLOSED) return;
        state = State.CLOSED;
        release();
    }

    private void release() {
        lease.close();
        if (pending != null) {
            pending.cancel(true);
            WORKER.remove(pending);
            pending = null;
        }
        for (var sound : sounds) {
            sound.close();
            minecraft.getSoundManager().stop(sound);
        }
        sounds.clear();
        audio = null;
        if (renderer != null) {
            renderer.close();
            renderer = null;
        }
        destinations = List.of();
    }
}
