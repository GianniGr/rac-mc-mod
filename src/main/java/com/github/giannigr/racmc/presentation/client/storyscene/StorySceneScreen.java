package com.github.giannigr.racmc.presentation.client.storyscene;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.storyscene.StoryScene;
import com.github.giannigr.racmc.games.rac1.asset.storyscene.StorySceneDescriptor;
import com.github.giannigr.racmc.games.rac1.asset.storyscene.StorySceneImporter;
import com.github.giannigr.racmc.games.rac1.asset.storyscene.StorySceneImporter.TrackSelection;
import com.github.giannigr.racmc.games.rac1.asset.storyscene.StorySceneLanguage;
import com.github.giannigr.racmc.presentation.level.NovalisLevelDisplay;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.settings.CutscenePreferences;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.lwjgl.glfw.GLFW;

/** Screen-local input and resource ownership. The connected world continues to tick. */
final class StorySceneScreen extends Screen {
    private static final ThreadPoolExecutor LOADER = new ThreadPoolExecutor(0, 1, 15, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), work -> {
                var thread = new Thread(work, "racmc-story-scene");
                thread.setDaemon(true);
                return thread;
            });
    private final Minecraft client;
    private final Rac1MediaManager media;
    private final ClientLevel level;
    private final LocalPlayer player;
    private final ClientPacketListener connection;
    private final CameraType cameraType;
    private final long generation, epoch;
    private final Function<Rac1DiscRevision, Optional<StorySceneDescriptor>> selection;
    private FutureTask<StoryScene> pending;
    private FutureTask<Void> mediaCheck;
    private long nextMediaCheck;
    private StoryScene scene;
    private StorySceneActors actors;
    private StorySceneVoice voice;
    private final StoryScenePlayback clock = new StoryScenePlayback();
    private StoryScenePreview.View view;
    private int tick;
    private boolean closed;

    StorySceneScreen(Minecraft client, Rac1MediaManager media, long generation,
                     Function<Rac1DiscRevision, Optional<StorySceneDescriptor>> selection) {
        super(Component.literal("Original story scene preview"));
        this.client = client;
        this.media = media;
        this.generation = generation;
        level = client.level;
        player = client.player;
        connection = client.getConnection();
        cameraType = client.options.getCameraType();
        epoch = Rac1ImportedItemDrawing.epoch();
        this.selection = selection;
    }

    boolean current() {
        return !closed && client.screen == this && client.level == level && client.player == player
                && client.getConnection() == connection && client.getOverlay() == null
                && client.options.getCameraType() == cameraType && StoryScenePreview.hasControl(client, player)
                && media.isReady() && !media.isChecking() && media.generation() == generation
                && Rac1ImportedItemDrawing.epoch() == epoch
                && clock.audioCurrent()
                && NovalisLevelDisplay.status(level, generation) == NovalisLevelDisplay.Status.READY;
    }

    void focus(boolean focused, long now) {
        if (closed) return;
        if (!current()) {
            onClose();
            return;
        }
        if (clock.focus(focused, now) && voice != null) {
            try {
                voice.pause(client.getSoundManager(), !focused);
            } catch (RuntimeException failure) {
                failed();
            }
        }
    }

    void advance() {
        if (!current()) {
            onClose();
            return;
        }
        try {
            long now = System.nanoTime();
            clock.acquireAudio(() -> StorySceneAudio.acquire(client.getSoundManager()));
            focus(client.isWindowActive(), now);
            if (!clock.started()) {
                if (!clock.canStart() || !prepare()) return;
                now = System.nanoTime();
            }
            tick = clock.tick(now);
            if (clock.finished(tick)) {
                onClose();
                return;
            }
            view = tick >= 0 ? cameraForFrame() : null;
            if (clock.focused() && voice == null && tick >= scene.speechStartTick()) {
                var speech = scene.speech().orElse(null);
                int sample = scene.speechSampleAt(tick);
                if (speech != null && sample < speech.samples()) {
                    voice = new StorySceneVoice(speech, sample);
                    clock.admit(voice);
                    voice.play(client.getSoundManager());
                }
            }
        } catch (InterruptedException stopped) {
            onClose();
            Thread.currentThread().interrupt();
        } catch (ExecutionException | RuntimeException failure) {
            failed();
        }
    }

    void maintain() {
        if (!current()) {
            onClose();
            return;
        }
        if (!clock.started()) return;
        try {
            monitorMedia(System.nanoTime());
        } catch (InterruptedException stopped) {
            onClose();
            Thread.currentThread().interrupt();
        } catch (ExecutionException | RuntimeException failure) {
            failed();
        }
    }

    private boolean prepare() throws ExecutionException, InterruptedException {
        if (pending == null) {
            var tracks = selectTracks(CutscenePreferences.snapshot(), client.getLanguageManager().getSelected());
            pending = new FutureTask<>(() -> {
                try (var lease = generationLease()) {
                    var descriptor = selection.apply(lease.revision())
                            .orElseThrow(() -> new IOException("Story scene revision unavailable"));
                    return StorySceneImporter.load(lease, descriptor, tracks);
                }
            });
            LOADER.execute(pending);
        }
        if (!pending.isDone()) return false;
        scene = pending.get();
        pending = null;
        actors = new StorySceneActors(scene);
        long now = System.nanoTime();
        clock.start(now, scene.descriptor(), scene.speechStartTick());
        nextMediaCheck = now + TimeUnit.SECONDS.toNanos(1);
        return true;
    }

    static TrackSelection selectTracks(CutscenePreferences.Snapshot preferences, String minecraftLanguage) {
        var subtitles = preferences.subtitleLanguage().requestedLanguageCode(minecraftLanguage)
                .map(StorySceneLanguage::fromLocale).orElse(StorySceneLanguage.ENGLISH);
        var voice = preferences.voiceLanguage().requestedLanguageCode(minecraftLanguage)
                .map(StorySceneLanguage::fromLocale).orElse(StorySceneLanguage.ENGLISH);
        return new TrackSelection(preferences.subtitlesEnabled(), subtitles, preferences.dialogueEnabled(), voice);
    }

    private Rac1MediaLease generationLease() throws IOException {
        var lease = media.leaseCurrent();
        if (lease.generation() == generation) return lease;
        lease.close();
        throw new IOException("Story scene media generation changed");
    }

    private void monitorMedia(long now) throws ExecutionException, InterruptedException {
        if (mediaCheck != null && mediaCheck.isDone()) {
            mediaCheck.get();
            mediaCheck = null;
        }
        if (mediaCheck == null && now - nextMediaCheck >= 0) {
            nextMediaCheck = now + TimeUnit.SECONDS.toNanos(1);
            mediaCheck = new FutureTask<>(() -> {
                try (var lease = generationLease()) {
                    lease.checkValid();
                }
                return null;
            });
            LOADER.execute(mediaCheck);
        }
    }

    StoryScenePreview.View view() { return view; }

    private StoryScenePreview.View cameraForFrame() {
        var record = scene.camera(tick);
        int w = client.getWindow().getWidth(), h = client.getWindow().getHeight();
        return transformCamera(record, (double) Math.max(w, 1) / Math.max(h, 1));
    }

    static StoryScenePreview.View transformCamera(StoryScene.Camera record, double aspect) {
        var p = record.eye();
        Vec3 eye = NovalisLevel.sourceToWorld(p.x(), p.y(), p.z());
        var f = record.forward();
        Vec3 forward = NovalisLevel.sourceToWorldDirection(f.x(), f.y(), f.z());
        var u = record.up();
        Vec3 up = NovalisLevel.sourceToWorldDirection(u.x(), u.y(), u.z());
        double yaw = Math.atan2(-forward.x, forward.z);
        double pitch = -Math.atan2(forward.y, forward.horizontalDistance());
        var right = new Vec3(-Math.cos(yaw), 0, -Math.sin(yaw));
        double roll = Math.atan2(up.dot(right), up.dot(right.cross(forward)));
        return new StoryScenePreview.View(eye, (float) Math.toDegrees(yaw), (float) Math.toDegrees(pitch),
                (float) Math.toDegrees(roll), record.verticalFov(aspect));
    }

    void drawActors(RenderLevelStageEvent event) {
        if (view() == null) return;
        try {
            actors.draw(tick, event.getCamera().getPosition(), event.getModelViewMatrix(),
                    event.getPoseStack(), client.renderBuffers().bufferSource());
        } catch (RuntimeException failure) {
            failed();
        }
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE) onClose();
        return true;
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (closed) return;
        if (!clock.started() || tick < 0) graphics.fill(0, 0, width, height, 0xff000000);
        if (!clock.started()) {
            graphics.drawCenteredString(font, "Preparing original story scene…", width / 2, height / 2, -1);
        } else if (tick >= 0 && !clock.finished(tick)) {
            scene.subtitle(tick).ifPresent(text -> {
                var lines = font.split(Component.literal(text), Math.max(1, width - 40));
                int y = height - 24 - lines.size() * font.lineHeight;
                for (var line : lines) {
                    int half = font.width(line) / 2;
                    graphics.fill(width / 2 - half - 4, y - 1, width / 2 + half + 4, y + font.lineHeight, 0x90000000);
                    graphics.drawCenteredString(font, line, width / 2, y, -1);
                    y += font.lineHeight;
                }
            });
        }
    }

    private void failed() {
        RacMcMod.LOGGER.warn("The local original story scene preview could not continue.");
        onClose();
    }

    @Override public void onClose() {
        removed();
        if (client.screen == this) client.setScreen(null);
    }

    @Override public void removed() {
        if (closed) return;
        closed = true;
        StoryScenePreview.released(this);
        cancel(pending);
        cancel(mediaCheck);
        pending = null;
        mediaCheck = null;
        view = null;
        try {
            if (voice != null) {
                voice.close();
                client.getSoundManager().stop(voice);
                voice = null;
            }
        } finally {
            try {
                clock.close();
            } finally {
                if (actors != null) actors.close();
                actors = null;
                scene = null;
            }
        }
    }

    private static void cancel(FutureTask<?> task) {
        if (task == null) return;
        task.cancel(true);
        LOADER.remove(task);
    }
}
