package com.github.giannigr.racmc.client.shiptravel;

import com.github.giannigr.racmc.asset.shiptravel.ShipTravelMedia;
import com.github.giannigr.racmc.client.RacMcClient;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Non-pausing local presentation. This screen alone owns the preparation, renderer and voices. */
final class ShipTravelScreen extends Screen {
    private static final Logger LOGGER = LoggerFactory.getLogger(ShipTravelScreen.class);
    private static final long LOAD_TIMEOUT = TimeUnit.SECONDS.toNanos(20);
    private final Minecraft client;
    private final ClientLevel level;
    private final ClientPacketListener connection;
    private final ShipTravelLoad.Selection selection;
    private final int language;
    private final ShipTravelPreview.Mode mode;
    private final int shipClass;
    private final List<ShipTravelCue> voices = new ArrayList<>(3);
    private final Consumer<GameShuttingDownEvent> shutdownListener = this::shutdown;

    private ShipTravelLoad<ShipTravelMedia> loading;
    private ShipTravelMedia media;
    private ShipTravelScene scene;
    private ShipTravelClock clock;
    private long loadStarted;
    private boolean listeningForShutdown;
    private boolean closed;
    private String failure;

    ShipTravelScreen(Minecraft client, ShipTravelLoad.Selection selection, String locale,
                     ShipTravelPreview.Mode mode, int shipClass) {
        super(Component.literal("Novalis flight preview"));
        this.client = client;
        this.level = client.level;
        this.connection = client.getConnection();
        this.selection = selection;
        this.language = gameLanguage(locale);
        this.mode = mode;
        this.shipClass = shipClass;
    }

    static int gameLanguage(String locale) {
        return switch (locale.toLowerCase(Locale.ROOT).split("[_-]", 2)[0]) {
            case "fr" -> 2;
            case "de" -> 3;
            case "es" -> 4;
            case "it" -> 5;
            default -> 0;
        };
    }

    @Override protected void init() {
        if (closed || loading != null || scene != null || failure != null) return;
        int requestedLanguage = language;
        try {
            loadStarted = System.nanoTime();
            loading = new ShipTravelLoad<>(RacMcClient.media(), selection,
                    lease -> ShipTravelMedia.load(lease, requestedLanguage));
            NeoForge.EVENT_BUS.addListener(GameShuttingDownEvent.class, shutdownListener);
            listeningForShutdown = true;
        } catch (RejectedExecutionException busy) {
            failed("The previous flight import is still finishing.", busy);
        }
    }

    @Override public boolean isPauseScreen() {
        return false;
    }

    private boolean ownsPresentation() {
        return !closed && client.screen == this && client.level == level
                && client.getConnection() == connection && connection.getConnection().isConnected()
                && client.isWindowActive() && selection.current(RacMcClient.media());
    }

    @Override public void tick() {
        if (!ownsPresentation()) onClose();
        else if (loading != null && System.nanoTime() - loadStarted >= LOAD_TIMEOUT) {
            failed("The verified flight media did not finish loading.", null);
        }
    }

    @Override public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        if (!ownsPresentation()) {
            onClose();
            return;
        }
        try {
            if (loading != null) publishReady();
            if (closed) return;
            if (scene != null) {
                var frame = clock.advance(System.nanoTime(), this::enterTick);
                if (frame == null || !ownsPresentation()) {
                    onClose();
                    return;
                }
                gui.flush();
                scene.render(frame);
                return;
            }
        } catch (ExecutionException unavailable) {
            failed("The selected disc flight media could not be prepared.", unavailable.getCause());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            onClose();
            return;
        } catch (IOException | RuntimeException unavailable) {
            failed("The original flight preview could not be drawn.", unavailable);
        }
        gui.fill(0, 0, width, height, 0xff000000);
        String text = failure == null ? "Preparing Novalis flight preview…" : failure + " Esc closes.";
        gui.drawCenteredString(font, text, width / 2, height / 2, 0xffffffff);
    }

    private void publishReady() throws ExecutionException, InterruptedException, IOException {
        var result = loading.takeReady();
        if (result == null) return;
        loading = null;
        if (!ownsPresentation() || result.generation() != selection.generation()) {
            onClose();
            return;
        }
        int[] order = mode == ShipTravelPreview.Mode.APPROACH_ONLY
                ? new int[]{ShipTravelMedia.APPROACH}
                : ShipTravelClock.ordinary(ThreadLocalRandom.current());
        int[] lengths = new int[5];
        for (int i = 0; i < lengths.length; i++) lengths[i] = result.variant(i).endTickExclusive();
        var timeline = new ShipTravelClock(result.ticksPerSecond(), lengths, order);
        var prepared = new ShipTravelScene(result, shipClass);
        if (!ownsPresentation()) {
            prepared.close();
            onClose();
            return;
        }
        scene = prepared;
        media = result;
        clock = timeline;
        LOGGER.info("Ship travel preview {}: class {}, {} Hz, Novalis caption entry {}",
                mode, shipClass, media.ticksPerSecond(), media.novalis().captionEntry());
        if (media.canopyGeometry(shipClass).isEmpty()) {
            LOGGER.info("Ship travel preview: original canopy geometry unavailable for class {}", shipClass);
        }
    }

    private void enterTick(int variant, int rawTick) {
        scene.enterTick(variant, rawTick);
        var cue = media.variant(variant).cue();
        if (rawTick != cue.rawTick() || !ownsPresentation()) return;
        var sound = new ShipTravelCue(cue.id(), pcm16le(cue.pcm()), cue.sampleRate(), 1);
        voices.add(sound);
        client.getSoundManager().play(sound);
        LOGGER.info("Ship travel preview variant {} raw tick {}: cue {} at {} Hz",
                variant, rawTick, cue.id(), cue.sampleRate());
    }

    static byte[] pcm16le(short[] samples) {
        byte[] pcm = new byte[samples.length * 2];
        for (int i = 0; i < samples.length; i++) {
            pcm[i * 2] = (byte) samples[i];
            pcm[i * 2 + 1] = (byte) (samples[i] >>> 8);
        }
        return pcm;
    }

    private void failed(String reason, Throwable error) {
        // Read failures can include the user's local disc path.
        if (error != null) LOGGER.warn("Ship travel preview failed ({})", error.getClass().getSimpleName());
        failure = reason;
        release();
    }

    @Override public void onClose() {
        removed();
        if (client.screen == this) client.setScreen(null);
    }

    @Override public void removed() {
        if (closed) return;
        closed = true;
        release();
    }

    private void shutdown(GameShuttingDownEvent event) {
        if (client.isSameThread()) removed();
    }

    private void release() {
        if (listeningForShutdown) {
            NeoForge.EVENT_BUS.unregister(shutdownListener);
            listeningForShutdown = false;
        }
        if (loading != null) {
            loading.close();
            loading = null;
        }
        for (var voice : voices) {
            voice.close();
            try {
                client.getSoundManager().stop(voice);
            } catch (RuntimeException error) {
                LOGGER.warn("Could not stop a ship travel preview voice ({})", error.getClass().getSimpleName());
            }
        }
        voices.clear();
        if (scene != null) {
            var renderer = scene;
            scene = null;
            renderer.close();
        }
        clock = null;
        media = null;
    }
}
