package com.github.giannigr.racmc.presentation.client.shipmap;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.shipmap.media.GalacticMapPresentation;
import com.github.giannigr.racmc.presentation.client.shipmap.media.GalacticMapPresentation.Destination;
import com.github.giannigr.racmc.presentation.client.shipmap.media.GalacticMapPresentation.State;
import com.github.giannigr.racmc.presentation.client.shiptravel.ShipTravelPreparation;
import com.github.giannigr.racmc.presentation.client.shiptravel.ShipTravelScreen;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.BlastOff;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Presentation;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Probe;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Stage;
import com.github.giannigr.racmc.gameplay.ship.travel.ShipTravelNetwork.Status;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.Future;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

final class GalacticMapScreen extends Screen {
    private static final String TEXT = "screen.racmc.galactic_map.";
    private static final int[] ACTION_KEYS = {
            GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_ESCAPE,
            GLFW.GLFW_KEY_SPACE, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER
    };
    private enum Page { BROWSE, CONFIRM, REQUESTED }

    private final GalacticMapPilot pilot;
    private final GalacticMapRoute route;
    private final GalacticMapInput.ScreenPress presses = new GalacticMapInput.ScreenPress();
    private Page page = Page.BROWSE;
    private GalacticMapPresentation presentation;
    private ShipTravelPreparation preparation;
    private List<Destination> destinations = List.of();
    private int selected;
    private long clientTick;
    private Button back;
    private Button select;
    private Button blastOff;
    private Future<?> pendingLease;
    private boolean displayed;
    private boolean invalidated;
    private boolean loggingOut;

    GalacticMapScreen(GalacticMapPilot pilot) {
        super(Component.translatable(TEXT + "title"));
        this.pilot = pilot;
        this.route = new GalacticMapRoute(pilot.seat());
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
            RacMcMod.LOGGER.warn("Could not prepare original Galactic Map ({})", failure.getClass().getSimpleName());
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
        abortRoute();
        route.forget();
        returnToBrowse();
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
        select = addRenderableWidget(new SilentButton(Button.builder(Component.empty(), button -> selectDestination())));
        blastOff = addRenderableWidget(new SilentButton(Button.builder(
                Component.translatable(TEXT + "blast_off"), button -> requestBlastOff())));
        back = addRenderableWidget(new SilentButton(Button.builder(
                Component.translatable(TEXT + "back_to_map"), button -> onClose())));
        updateButtons();
        if (back.visible) setInitialFocus(page == Page.CONFIRM && blastOff.active ? blastOff : back);
    }

    void update() {
        if (!valid()) {
            invalidate();
            // Vanilla only re-grabs the mouse for a focused window.
            if (minecraft.isWindowActive()) onClose();
        } else {
            var state = updatePresentation();
            clientTick++;
            updateTravel(state);
            updateButtons();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (page != Page.BROWSE) {
            if (page == Page.REQUESTED) {
                abortRoute();
                route.forget();
            }
            returnToBrowse();
            return;
        }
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
        if (page == Page.BROWSE && displayed && updatePresentation() == State.READY && !destinations.isEmpty()) {
            int next = GalacticMapInput.step(selected, direction, destinations.size());
            if (next != selected) {
                abort(route.abandon());
                selected = next;
                route.view(viewedRoute());
                presentation.onSelectionChange(destinations.get(selected).id());
                updateButtons();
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
        if (page != Page.BROWSE && state == State.READY) {
            graphics.fill(0, 0, width, height, 0xF00D1828);
            drawLine(graphics, destinationText("confirm_destination"),
                    Math.max(0, canvasHeight / 2 - font.lineHeight - 2), 0xFFFFFF);
            drawLine(graphics, confirmationStatus(), canvasHeight / 2 + 2, 0xCBD9EC);
            return;
        }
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
        boolean routeSelected = viewedRoute() != null;
        var reference = Component.translatable(TEXT + (routeSelected ? "browse"
                : state == State.READY && displayed && destinations.size() > 1 ? "reference_browse" : "reference_only"))
                .append("  |  ").append(Component.translatable("key.keyboard.escape"))
                .append(": ").append(Component.translatable(TEXT + "back"));
        drawLine(graphics, reference, canvasHeight + 1, 0xCBD9EC);
        drawLine(graphics, routeStatus(routeSelected), canvasHeight + 1 + font.lineHeight, 0xFFFFFF);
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
        var text = getTitle().copy().append(". ").append(page == Page.BROWSE
                ? routeStatus(viewedRoute() != null) : confirmationStatus());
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

    private @Nullable ResourceLocation viewedRoute() {
        return displayed && !destinations.isEmpty() ? GalacticMapRoute.destination(destinations.get(selected).id()) : null;
    }

    private boolean supportsRoute() {
        var listener = pilot.connection();
        return listener.hasChannel(Probe.TYPE) && listener.hasChannel(BlastOff.TYPE)
                && listener.hasChannel(Presentation.TYPE) && listener.hasChannel(Status.TYPE);
    }

    private boolean canSelectDestination() {
        return viewedRoute() != null && presentation != null && presentation.blastOffClip() != null
                && supportsRoute() && route.available(pilot.level().getGameTime())
                // A replicated loss of ground support can invalidate the display before the offer expires.
                && pilot.ship().groundSerial() != 0;
    }

    private void updateTravel(State state) {
        if (page == Page.REQUESTED && (state != State.READY || route.responseTimedOut(clientTick))) {
            abortRoute();
            route.forget();
            returnToBrowse();
        }
        var viewed = viewedRoute();
        if (viewed == null) abort(route.abandon());
        route.view(viewed);
        if (page == Page.CONFIRM && !canSelectDestination()) returnToBrowse();
        if (page == Page.BROWSE && supportsRoute()) {
            var probe = route.probe(clientTick, pilot.level().getGameTime());
            if (probe != null) PacketDistributor.sendToServer(probe);
        }
    }

    private void selectDestination() {
        if (page != Page.BROWSE || !valid() || !canSelectDestination()) return;
        preparation = ShipTravelPreparation.start(minecraft);
        page = Page.CONFIRM;
        updateButtons();
        setInitialFocus(back);
    }

    private void requestBlastOff() {
        if (page != Page.CONFIRM || !valid() || !canSelectDestination()
                || preparation == null || preparation.state() != ShipTravelPreparation.State.READY) return;
        var request = route.blastOff(clientTick, pilot.level().getGameTime());
        if (request == null) return;
        page = Page.REQUESTED;
        updateButtons();
        PacketDistributor.sendToServer(request);
    }

    void receiveTravelStatus(Status status, Connection packetConnection) {
        if (pilot.connection().getConnection() != packetConnection || !valid()
                || !route.receive(status, clientTick)) return;
        if (page != Page.REQUESTED) return;
        if (status.stage() == Stage.ACCEPTED) {
            var clip = presentation == null ? null : presentation.blastOffClip();
            if (preparation != null && ShipTravelScreen.openAccepted(minecraft, status, preparation, clip,
                    () -> pilot.matches(GalacticMapPilot.current(minecraft)))) return;
            abort(new Presentation(status.seat(), status.route(), status.requestId(), status.offerId(), false));
            minecraft.player.displayClientMessage(ShipTravelScreen.flightMessage(status.route(), "unavailable"), true);
        }
        returnToBrowse();
    }

    private void abortRoute() {
        var offer = route.pendingOffer();
        abort(offer == null ? route.abandon()
                : new Presentation(offer.seat(), offer.route(), offer.requestId(), offer.offerId(), false));
    }

    private void abort(@Nullable Presentation cancellation) {
        if (cancellation != null && minecraft.getConnection() == pilot.connection()
                && pilot.connection().getConnection().isConnected()
                && pilot.connection().hasChannel(Presentation.TYPE)) {
            PacketDistributor.sendToServer(cancellation);
        }
    }

    private void returnToBrowse() {
        boolean leavingConfirmation = page != Page.BROWSE;
        page = Page.BROWSE;
        if (preparation != null) {
            preparation.close();
            preparation = null;
        }
        if (leavingConfirmation && !invalidated) {
            updateButtons();
        }
    }

    private Component routeStatus(boolean routeSelected) {
        if (!routeSelected) {
            return Component.translatable(TEXT + (displayed && supportsRoute()
                    ? "reference_destination" : "travel_unavailable"));
        }
        if (!supportsRoute()) return Component.translatable(TEXT + "unsupported_server");
        if (route.available(pilot.level().getGameTime())) {
            if (pilot.ship().groundSerial() == 0) return destinationText("park_for_destination");
            boolean clipReady = presentation != null && presentation.blastOffClip() != null;
            return clipReady ? destinationText("destination_available")
                    : Component.translatable(TEXT + "travel_media_unavailable");
        }
        return switch (route.failure()) {
            case NONE -> destinationText("checking_destination");
            case NOT_PARKED -> destinationText("park_for_destination");
            case UNSAFE_BERTH -> Component.translatable(TEXT + "unsafe_departure");
            case ROOM_UNAVAILABLE, ARRIVAL_BLOCKED -> destinationText("arrival_unavailable");
            default -> destinationText("destination_unavailable");
        };
    }

    private Component destinationText(String key) {
        return Component.translatable(TEXT + key, destinations.get(selected).displayName());
    }

    private Component confirmationStatus() {
        if (page == Page.REQUESTED) return Component.translatable(TEXT + "awaiting_blast_off");
        var state = preparation == null ? ShipTravelPreparation.State.UNAVAILABLE : preparation.state();
        return switch (state) {
            case LOADING -> Component.translatable(TEXT + "preparing_flight");
            case READY -> viewedRoute() == null ? Component.translatable(TEXT + "travel_media_unavailable")
                    : destinationText("confirm_prompt");
            case UNAVAILABLE -> Component.translatable(TEXT + "travel_media_unavailable");
        };
    }

    private void updateButtons() {
        select.visible = page == Page.BROWSE && canSelectDestination();
        if (select.visible) select.setMessage(destinationText("select_destination"));
        blastOff.visible = page == Page.CONFIRM;
        blastOff.active = blastOff.visible && preparation != null
                && preparation.state() == ShipTravelPreparation.State.READY;
        back.visible = page != Page.BROWSE;
        int buttonWidth = Math.min(Button.SMALL_WIDTH, blastOff.visible ? Math.max(1, (width - 4) / 2) : width);
        int y = Math.max(0, height - Button.DEFAULT_HEIGHT - 2);
        int center = (width - buttonWidth) / 2;
        back.setRectangle(buttonWidth, Button.DEFAULT_HEIGHT, blastOff.visible ? width / 2 + 2 : center, y);
        select.setRectangle(buttonWidth, Button.DEFAULT_HEIGHT, center, y);
        blastOff.setRectangle(buttonWidth, Button.DEFAULT_HEIGHT, width / 2 - buttonWidth - 2, y);
        if ((getFocused() == select && !select.visible)
                || (getFocused() == blastOff && !blastOff.active)
                || (getFocused() == back && !back.visible)) {
            setFocused(null);
        }
        if (getFocused() == null) {
            if (select.visible) setInitialFocus(select);
            else if (back.visible) setInitialFocus(back);
        }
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
