package com.github.giannigr.racmc.presentation.client.shifty;

import com.github.giannigr.racmc.presentation.client.screen.Rac1ScreenLayout;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Command;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Reply;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Status;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;

/** One-item offer over the live world, independent of optional original sound. */
final class Rac1ShiftyScreen extends Screen {
    private static final int PANEL_HEIGHT = 105;
    private final Rac1ShiftyConfirmation interaction;
    private final BooleanSupplier sessionCurrent;
    private final LongSupplier gameTime;
    private final Consumer<Command> send;
    private Button confirm;
    private Button cancel;
    private int left;
    private int top;
    private int panelWidth;

    Rac1ShiftyScreen(UUID token, BooleanSupplier sessionCurrent, LongSupplier gameTime,
                     Consumer<Command> send) {
        super(Component.translatable("screen.racmc.shifty.title"));
        interaction = new Rac1ShiftyConfirmation(token);
        this.sessionCurrent = sessionCurrent;
        this.gameTime = gameTime;
        this.send = send;
    }

    UUID token() {
        return interaction.token();
    }

    void requestQuote() {
        send(interaction.requestQuote());
    }

    void reply(Reply packet) {
        if (!sessionCurrent.getAsBoolean()) {
            onClose();
            return;
        }
        if (!interaction.receive(packet)) return;
        if (interaction.outcome() == Status.INVALID_SESSION) {
            minecraft.player.displayClientMessage(status(gameTime.getAsLong()), true);
            onClose();
            return;
        }
        send(interaction.finishServerSession());
        updateButtons();
        if (interaction.outcome() != null && cancel != null) setInitialFocus(cancel);
    }

    @Override protected void init() {
        KeyMapping.releaseAll();
        panelWidth = Rac1ScreenLayout.contentWidth(width);
        left = (width - panelWidth) / 2;
        top = Math.max(0, height - PANEL_HEIGHT - 12);
        int buttonWidth = (panelWidth - 24) / 2;
        confirm = addRenderableWidget(new SilentButton(left + 8, top + 76, buttonWidth,
                Component.translatable("screen.racmc.shifty.confirm"), button -> {
                    if (sessionCurrent.getAsBoolean()) send(interaction.confirm(gameTime.getAsLong()));
                    updateButtons();
                }));
        cancel = addRenderableWidget(new SilentButton(left + panelWidth - 8 - buttonWidth, top + 76,
                buttonWidth, Component.translatable("gui.cancel"), button -> onClose()));
        setInitialFocus(cancel);
        updateButtons();
    }

    private void updateButtons() {
        if (confirm == null) return;
        boolean finished = interaction.outcome() != null;
        confirm.visible = !finished;
        confirm.active = sessionCurrent.getAsBoolean() && interaction.canConfirm(gameTime.getAsLong());
        cancel.setMessage(Component.translatable(finished ? "gui.done" : "gui.cancel"));
    }

    @Override public void tick() {
        if (!sessionCurrent.getAsBoolean()) {
            onClose();
            return;
        }
        updateButtons();
    }

    @Override public boolean isPauseScreen() {
        return false;
    }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {}

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(left, top, left + panelWidth, top + PANEL_HEIGHT, 0xeb202830);
        graphics.drawCenteredString(font, title, width / 2, top + 9, 0xffffff);
        long now = gameTime.getAsLong();
        boolean presentingQuote = interaction.quote() != null && interaction.outcome() == null
                && !interaction.awaitingResult() && !interaction.expired(now);
        var lines = font.split(status(now), panelWidth - 16);
        int y = top + 29;
        int linesDrawn = 0;
        for (var line : lines) {
            if (y + font.lineHeight > top + 72) break;
            graphics.drawCenteredString(font, line, width / 2, y, 0xffe6a3);
            y += font.lineHeight;
            linesDrawn++;
        }
        super.render(graphics, mouseX, mouseY, partialTick);
        if (presentingQuote && linesDrawn != 0 && linesDrawn == lines.size()) interaction.quoteRendered();
        updateButtons();
    }

    @Override public void removed() {
        interaction.close().forEach(send);
    }

    private Component status(long now) {
        var outcome = interaction.outcome();
        var quote = interaction.quote();
        if (outcome == Status.PURCHASED) {
            return Component.translatable("screen.racmc.shifty.purchased", itemName(), quote.rounds(),
                    price(quote.price()));
        }
        if (outcome != null) {
            return Component.translatable("screen.racmc.shifty.result." + outcome.name().toLowerCase(Locale.ROOT));
        }
        if (interaction.awaitingResult()) return Component.translatable("screen.racmc.shifty.wait");
        if (quote == null) return Component.translatable("screen.racmc.shifty.checking");
        if (interaction.expired(now)) {
            return Component.translatable("screen.racmc.shifty.result.stale_quote");
        }
        return Component.translatable("screen.racmc.shifty.offer", itemName(), quote.rounds(), price(quote.price()));
    }

    private static Component itemName() {
        return Component.translatable("item.racmc.ryno");
    }

    private static String price(long bolts) {
        return String.format(Locale.ROOT, "%,d", bolts);
    }

    private void send(Command command) {
        if (command != null) send.accept(command);
    }

    private static final class SilentButton extends Button {
        private SilentButton(int x, int y, int width, Component message, OnPress press) {
            super(x, y, width, 20, message, press, DEFAULT_NARRATION);
        }

        @Override public void playDownSound(SoundManager manager) {}
    }
}
