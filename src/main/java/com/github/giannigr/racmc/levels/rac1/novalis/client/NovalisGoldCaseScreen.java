package com.github.giannigr.racmc.levels.rac1.novalis.client;

import com.github.giannigr.racmc.presentation.client.screen.Rac1ScreenLayout;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldCaseNetwork.Decision;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldCaseNetwork.Offer;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldCaseNetwork.Result;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldCaseNetwork.Status;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** A private case quote, with one explicit confirmation after its prices have been displayed. */
final class NovalisGoldCaseScreen extends Screen {
    private static final String TEXT = "screen.racmc.novalis_gold_case.";
    private static final int PANEL_HEIGHT = 112;
    private static final int[] ACTIVATION_KEYS = {GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_SPACE};

    private final Offer offer;
    private final BooleanSupplier current;
    private final LongSupplier gameTime;
    private final Consumer<Decision> send;
    private final Set<Integer> heldActivation = new HashSet<>();
    private boolean rendered;
    private boolean sent;
    private Status outcome;
    private Button confirm;
    private Button cancel;
    private int panelWidth;
    private int left;
    private int top;

    NovalisGoldCaseScreen(Offer offer, BooleanSupplier current, LongSupplier gameTime, Consumer<Decision> send) {
        super(Component.translatable(TEXT + "name", baseName(offer)));
        this.offer = offer;
        this.current = current;
        this.gameTime = gameTime;
        this.send = send;
    }

    boolean matches(UUID quoteId) {
        return offer.quoteId().equals(quoteId);
    }

    void result(Result packet) {
        if (!matches(packet.quoteId()) || !sent || outcome != null) return;
        outcome = packet.status();
        updateButtons();
        setInitialFocus(cancel);
    }

    @Override
    protected void init() {
        KeyMapping.releaseAll();
        heldActivation.clear();
        for (int key : ACTIVATION_KEYS) {
            if (InputConstants.isKeyDown(minecraft.getWindow().getWindow(), key)) heldActivation.add(key);
        }
        rendered = false;
        panelWidth = Rac1ScreenLayout.contentWidth(width);
        left = (width - panelWidth) / 2;
        top = Math.max(0, height - PANEL_HEIGHT - 12);
        int buttonWidth = (panelWidth - 24) / 2;
        confirm = addRenderableWidget(Button.builder(Component.translatable(TEXT + "confirm"), button -> confirm())
                .bounds(left + 8, top + 84, buttonWidth, 20).build());
        cancel = addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), button -> onClose())
                .bounds(left + panelWidth - 8 - buttonWidth, top + 84, buttonWidth, 20).build());
        setInitialFocus(cancel);
        updateButtons();
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        for (int activation : ACTIVATION_KEYS) {
            if (key == activation && !heldActivation.add(key)) return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int key, int scanCode, int modifiers) {
        heldActivation.remove(key);
        return super.keyReleased(key, scanCode, modifiers);
    }

    @Override
    public void tick() {
        if (!current.getAsBoolean()) {
            minecraft.setScreen(null);
        } else {
            updateButtons();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {}

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(left, top, left + panelWidth, top + PANEL_HEIGHT, 0xeb202830);
        graphics.drawCenteredString(font, title, width / 2, top + 8, 0xffe6a3);
        int y = top + 25;
        y = drawLines(graphics, Component.translatable(TEXT + "normal", amount(offer.normalPrice()),
                amount(offer.normalBalance())), y);
        y = drawLines(graphics, Component.translatable(TEXT + "gold", amount(offer.goldPrice()),
                amount(offer.goldAvailable())), y);
        y = drawLines(graphics, message(), y + 4);
        super.render(graphics, mouseX, mouseY, partialTick);
        rendered = y <= top + 82 && top + PANEL_HEIGHT <= height;
        updateButtons();
    }

    @Override
    public void removed() {
        if (!sent) send.accept(new Decision(offer.quoteId(), offer.weapon(), false));
    }

    @Override
    public void onClose() {
        if (!sent && offer.blockingStatus() == null && current.getAsBoolean()
                && gameTime.getAsLong() < offer.expiresAt()) {
            minecraft.player.displayClientMessage(Component.translatable(TEXT + "cancelled"), true);
        }
        super.onClose();
    }

    private void confirm() {
        if (!canConfirm()) return;
        sent = true;
        send.accept(new Decision(offer.quoteId(), offer.weapon(), true));
        updateButtons();
        setInitialFocus(cancel);
    }

    private boolean canConfirm() {
        return rendered && !sent && offer.blockingStatus() == null && gameTime.getAsLong() < offer.expiresAt()
                && current.getAsBoolean();
    }

    private void updateButtons() {
        var blocked = offer.blockingStatus();
        confirm.visible = !sent && blocked == null && gameTime.getAsLong() < offer.expiresAt();
        confirm.active = canConfirm();
        cancel.setMessage(Component.translatable(blocked != null || sent || !confirm.visible ? "gui.done" : "gui.cancel"));
    }

    private Component message() {
        if (outcome != null) return status(outcome);
        if (sent) return Component.translatable(TEXT + "pending");
        if (offer.blockingStatus() != null) return status(offer.blockingStatus());
        if (gameTime.getAsLong() >= offer.expiresAt()) return Component.translatable(TEXT + "expired");
        return Component.translatable(TEXT + "prompt");
    }

    private Component status(Status status) {
        return Component.translatable(TEXT + status.name().toLowerCase(Locale.ROOT), title, baseName(offer));
    }

    private int drawLines(GuiGraphics graphics, Component text, int y) {
        for (var line : font.split(text, panelWidth - 16)) {
            if (y + font.lineHeight <= top + 82) graphics.drawCenteredString(font, line, width / 2, y, 0xffffff);
            y += font.lineHeight;
        }
        return y;
    }

    private static Component baseName(Offer offer) {
        return Component.translatable("item." + offer.weapon().baseItemId().replace(':', '.'));
    }

    private static String amount(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }
}
