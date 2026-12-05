package com.github.giannigr.racmc.presentation.client.helga;

import com.github.giannigr.racmc.presentation.client.screen.Rac1ScreenLayout;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Decision;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Offer;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Result;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Status;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Native review with Cancel focused and an independent confirmation after the terms have been drawn. */
final class HelgaSaleScreen extends Screen {
    private final Offer offer;
    private final HelgaReview review;
    private final BooleanSupplier sessionCurrent;
    private final LongSupplier gameTime;
    private final Consumer<Decision> send;
    private Button confirm;
    private Button cancel;
    private int panelWidth;
    private int left;
    private int top;

    HelgaSaleScreen(Offer offer, BooleanSupplier sessionCurrent, LongSupplier gameTime, Consumer<Decision> send) {
        super(Component.translatable("entity.racmc.helga"));
        this.offer = offer;
        review = new HelgaReview(offer);
        this.sessionCurrent = sessionCurrent;
        this.gameTime = gameTime;
        this.send = send;
    }

    boolean matches(UUID token) { return review.matches(token); }

    void result(Result packet) {
        if (!review.receive(packet)) return;
        updateButtons();
        if (cancel != null) setInitialFocus(cancel);
    }

    @Override protected void init() {
        KeyMapping.releaseAll();
        review.rendered(false);
        panelWidth = Rac1ScreenLayout.contentWidth(width);
        left = (width - panelWidth) / 2;
        top = Math.max(0, height - 122);
        int buttonWidth = (panelWidth - 24) / 2;
        confirm = addRenderableWidget(Button.builder(Component.translatable("screen.racmc.helga.confirm"),
                button -> confirm()).bounds(left + 8, top + 81, buttonWidth, 20).build());
        cancel = addRenderableWidget(Button.builder(Component.translatable("gui.cancel"),
                button -> onClose()).bounds(left + panelWidth - 8 - buttonWidth, top + 81, buttonWidth, 20).build());
        setInitialFocus(cancel);
        updateButtons();
    }

    private void confirm() {
        if (!sessionCurrent.getAsBoolean()) return;
        var decision = review.confirm(gameTime.getAsLong());
        if (decision != null) send.accept(decision);
        updateButtons();
    }

    private void updateButtons() {
        if (confirm == null) return;
        confirm.active = sessionCurrent.getAsBoolean() && review.canConfirm(gameTime.getAsLong());
        cancel.setMessage(Component.translatable(review.finished() || review.waiting() ? "gui.done" : "gui.cancel"));
    }

    @Override public void tick() {
        if (!sessionCurrent.getAsBoolean()) {
            onClose();
        } else {
            review.expire(gameTime.getAsLong());
            updateButtons();
        }
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {}

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(left, top, left + panelWidth, top + 110, 0xeb202830);
        graphics.drawCenteredString(font, title, width / 2, top + 9, 0xffffff);
        var terms = Component.translatable("screen.racmc.helga.offer", offer.quantity(),
                Component.translatable("item.racmc.swingshot"), String.format(Locale.ROOT, "%,d", offer.price()));
        var lines = font.split(terms, panelWidth - 16);
        int y = top + 27;
        for (var line : lines) {
            if (y + font.lineHeight > top + 52 || y + font.lineHeight > height) break;
            graphics.drawCenteredString(font, line, width / 2, y, 0xffe6a3);
            y += font.lineHeight;
        }
        review.rendered(!lines.isEmpty() && y == top + 27 + lines.size() * font.lineHeight);
        var status = statusText();
        if (status != null) {
            y = top + 54;
            for (var line : font.split(status, panelWidth - 16)) {
                if (y + font.lineHeight > top + 80) break;
                graphics.drawCenteredString(font, line, width / 2, y, 0xffffff);
                y += font.lineHeight;
            }
        }
        updateButtons();
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private Component statusText() {
        var status = review.status();
        if (status != Status.OFFERED) {
            return Component.translatable("screen.racmc.helga.result." + status.name().toLowerCase(Locale.ROOT));
        }
        return review.waiting() ? Component.translatable("screen.racmc.helga.wait") : null;
    }

    @Override public void removed() {
        var decision = review.close();
        if (decision != null) send.accept(decision);
    }
}
