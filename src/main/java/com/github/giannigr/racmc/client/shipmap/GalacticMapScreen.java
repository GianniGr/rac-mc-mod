package com.github.giannigr.racmc.client.shipmap;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.client.RacMcClient;
import com.github.giannigr.racmc.client.shipmap.media.GalacticMapPresentation;
import com.github.giannigr.racmc.client.shipmap.media.GalacticMapPresentation.Destination;
import com.github.giannigr.racmc.client.shipmap.media.GalacticMapPresentation.State;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.Future;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

final class GalacticMapScreen extends Screen {
    private static final String TEXT = "screen.racmc.galactic_map.";
    private static final int[] ACTION_KEYS = {
            GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_ESCAPE,
            GLFW.GLFW_KEY_SPACE, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER
    };
    private final GalacticMapPilot pilot;
    private final GalacticMapInput.ScreenPress presses = new GalacticMapInput.ScreenPress();
    private GalacticMapPresentation presentation;
    private List<Destination> destinations = List.of();
    private int selected;
    private Future<?> pendingLease;
    private boolean displayed;
    private boolean invalidated;
    private boolean loggingOut;

    GalacticMapScreen(GalacticMapPilot pilot) {
        super(Component.translatable(TEXT + "title"));
        this.pilot = pilot;
    }

    void opened() {
        long window = minecraft.getWindow().getWindow();
        for (int key : ACTION_KEYS) {
            if (InputConstants.isKeyDown(window, key)) presses.press(key);
        }
        var client = minecraft;
        var media = RacMcClient.media();
        var path = media.configuredPath().orElse(null);
        var content = RacMcClient.assets().content().orElse(null);
        if (path == null || content == null || !media.isReady() || media.isChecking()) return;

        var discKey = content.discKey();
        long generation = media.generation();
        pendingLease = Util.backgroundExecutor().submit(() -> {
            Rac1MediaLease lease = null;
            try {
                if (media.generation() == generation) lease = media.lease(path, discKey);
            } catch (IOException unavailable) {
                // A concurrent selection change can refuse an otherwise valid request.
            }
            var result = lease;
            client.execute(() -> prepare(result, generation));
        });
    }

    private void prepare(Rac1MediaLease lease, long generation) {
        pendingLease = null;
        if (lease == null) return;
        if (!valid() || lease.generation() != generation || !lease.isCurrent()) {
            lease.close();
            return;
        }
        try {
            presentation = GalacticMapPresentation.prepare(minecraft, lease);
        } catch (RuntimeException failure) {
            lease.close();
            RacMcMod.LOGGER.warn("Could not prepare original Galactic Map", failure);
            return;
        }
        presentation.requestOpen();
    }

    boolean valid() {
        return !invalidated && minecraft.screen == this && minecraft.isWindowActive()
                && minecraft.getOverlay() == null && pilot.matches(GalacticMapPilot.current(minecraft));
    }

    void invalidate() {
        invalidated = true;
        if (pendingLease != null) {
            pendingLease.cancel(false);
            pendingLease = null;
        }
        releasePresentation();
    }

    void logout() {
        loggingOut = true;
        invalidate();
    }

    @Override
    protected void init() {
        int buttonWidth = Math.min(Button.SMALL_WIDTH, width);
        var back = new SilentButton(Button.builder(Component.translatable(TEXT + "back"), button -> onClose())
                .bounds((width - buttonWidth) / 2, Math.max(0, height - Button.DEFAULT_HEIGHT - 2),
                        buttonWidth, Button.DEFAULT_HEIGHT));
        addRenderableWidget(back);
        setInitialFocus(back);
    }

    void update() {
        if (!valid()) {
            invalidate();
            // Vanilla only re-grabs the mouse for a focused window.
            if (minecraft.isWindowActive()) onClose();
        } else {
            updatePresentation();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        var player = minecraft.player;
        if (!loggingOut && minecraft.screen == this && minecraft.level != null && player != null && player.isAlive()
                && player.connection.getConnection().isConnected()) {
            minecraft.setScreen(null);
        }
    }

    @Override
    public void removed() {
        invalidate();
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (isActionKey(key) && (!presses.press(key) || !valid())) return true;
        if (key != GLFW.GLFW_KEY_UP && key != GLFW.GLFW_KEY_DOWN) {
            return super.keyPressed(key, scanCode, modifiers);
        }
        int direction = key == GLFW.GLFW_KEY_UP ? -1 : 1;
        if (displayed && updatePresentation() == State.READY && !destinations.isEmpty()) {
            int next = GalacticMapInput.step(selected, direction, destinations.size());
            if (next != selected) {
                selected = next;
                presentation.onSelectionChange(destinations.get(selected).id());
            }
        }
        return true;
    }

    @Override
    public boolean keyReleased(int key, int scanCode, int modifiers) {
        presses.release(key);
        return super.keyReleased(key, scanCode, modifiers);
    }

    private static boolean isActionKey(int key) {
        for (int action : ACTION_KEYS) {
            if (key == action) return true;
        }
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Dim the live view behind the original foreground without altering the cockpit camera.
        graphics.fill(0, 0, width, height, 0x66000000);
        State state = valid() ? updatePresentation() : State.CLOSED;
        int canvasHeight = Math.max(0, height - GalacticMapPresentation.FOOTER_HEIGHT);
        if (canvasHeight > 0) {
            if (state == State.READY && !destinations.isEmpty()) {
                presentation.render(graphics, width, height, destinations.get(selected).id());
                displayed = true;
            } else {
                drawLine(graphics, getTitle(), Math.max(0, canvasHeight / 2 - font.lineHeight), 0xFFFFFF);
                var message = Component.translatable(TEXT + (state == State.LOADING ? "loading" : "media_unavailable"));
                drawLine(graphics, message, canvasHeight / 2 + 2, 0xCBD9EC);
            }
        }

        graphics.fill(0, canvasHeight, width, height, 0xE00D1828);
        var reference = Component.translatable(TEXT + (state == State.READY && displayed && destinations.size() > 1
                ? "reference_browse" : "reference_only"));
        drawLine(graphics, reference, canvasHeight + 1, 0xCBD9EC);
        drawLine(graphics, Component.translatable(TEXT + "travel_unavailable"), canvasHeight + 1 + font.lineHeight,
                0xFFFFFF);
    }

    private void drawLine(GuiGraphics graphics, Component text, int y, int color) {
        float maxWidth = Math.max(1, width - 8);
        float scale = Math.min(1, maxWidth / Math.max(1, font.width(text)));
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(width / 2f, y, 0);
        pose.scale(scale, scale, 1);
        graphics.drawCenteredString(font, text, 0, 0, color);
        pose.popPose();
    }

    @Override
    public Component getNarrationMessage() {
        var text = getTitle().copy().append(". ").append(Component.translatable(TEXT + "travel_unavailable"));
        if (displayed && !destinations.isEmpty()) text.append(" ").append(destinations.get(selected).displayName());
        return text;
    }

    private State updatePresentation() {
        if (presentation == null) return pendingLease != null ? State.LOADING : State.FAILED;
        var media = RacMcClient.media();
        if (!media.isReady() || media.isChecking() || presentation.generation() != media.generation()) {
            releasePresentation();
            return State.FAILED;
        }
        var state = presentation.state();
        if (state == State.FAILED || state == State.CLOSED) releasePresentation();
        if (state == State.READY && destinations.isEmpty()) {
            destinations = presentation.destinations();
            if (!destinations.isEmpty()) presentation.onSelectionChange(destinations.getFirst().id());
        }
        return state;
    }

    private void releasePresentation() {
        if (presentation != null) {
            presentation.close();
            presentation = null;
        }
        destinations = List.of();
        selected = 0;
        displayed = false;
    }

    private static final class SilentButton extends Button {
        SilentButton(Builder builder) { super(builder); }
        @Override public void playDownSound(SoundManager manager) {}
    }
}
