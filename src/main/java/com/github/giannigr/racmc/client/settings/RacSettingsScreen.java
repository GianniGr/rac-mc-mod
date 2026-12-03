package com.github.giannigr.racmc.client.settings;

import com.github.giannigr.racmc.client.settings.CutscenePreferences.LanguagePreference;
import com.github.giannigr.racmc.client.settings.CutscenePreferences.Snapshot;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.MultiLineLabel;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

final class RacSettingsScreen extends Screen {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int BUTTON_HEIGHT = 20;
    private static final int ROW_HEIGHT = 24;
    private static final int CONTENT_HEIGHT = 200;
    private static final int MAX_WIDTH = 300;

    private final Screen parent;
    private final CutscenePreferenceStore preferences;
    private CycleButton<Boolean> subtitles;
    private CycleButton<LanguagePreference> subtitleLanguage;
    private CycleButton<Boolean> dialogue;
    private CycleButton<LanguagePreference> voiceLanguage;
    private boolean saveFailed;
    private int top;
    private int contentWidth;

    RacSettingsScreen(Screen parent, CutscenePreferenceStore preferences) {
        super(text("title"));
        this.parent = parent;
        this.preferences = preferences;
    }

    @Override
    protected void init() {
        // Vanilla rebuilds the widgets after resize. Retain the current unsaved choices.
        Snapshot draft = subtitles == null ? preferences.snapshot() : choices();
        top = Math.max(4, (height - CONTENT_HEIGHT) / 2);
        contentWidth = Math.min(MAX_WIDTH, width - 16);
        int left = (width - contentWidth) / 2;
        int row = top + 50;
        subtitles = addRenderableWidget(CycleButton.onOffBuilder(draft.subtitlesEnabled())
                .create(left, row, contentWidth, BUTTON_HEIGHT, text("subtitles")));
        subtitleLanguage = addLanguageButton(left, row + ROW_HEIGHT, "subtitle_language", draft.subtitleLanguage());
        dialogue = addRenderableWidget(CycleButton.onOffBuilder(draft.dialogueEnabled())
                .create(left, row + 2 * ROW_HEIGHT, contentWidth, BUTTON_HEIGHT, text("dialogue")));
        voiceLanguage = addLanguageButton(left, row + 3 * ROW_HEIGHT, "voice_language", draft.voiceLanguage());

        int buttonWidth = (contentWidth - 8) / 3;
        addRenderableWidget(Button.builder(text("reset"), button -> reset())
                .tooltip(Tooltip.create(text("reset_help")))
                .bounds(left, top + 148, buttonWidth, BUTTON_HEIGHT).build());
        addRenderableWidget(Button.builder(text("save"), button -> save())
                .bounds(width / 2 - buttonWidth / 2, top + 148, buttonWidth, BUTTON_HEIGHT).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), button -> onClose())
                .bounds(left + contentWidth - buttonWidth, top + 148, buttonWidth, BUTTON_HEIGHT).build());
    }

    private CycleButton<LanguagePreference> addLanguageButton(int left, int row, String label,
                                                               LanguagePreference initial) {
        return addRenderableWidget(CycleButton.<LanguagePreference>builder(language -> text("language." + language.id()))
                .withValues(LanguagePreference.values()).withInitialValue(initial)
                .create(left, row, contentWidth, BUTTON_HEIGHT, text(label)));
    }

    private Snapshot choices() {
        return new Snapshot(subtitles.getValue(), subtitleLanguage.getValue(), dialogue.getValue(), voiceLanguage.getValue());
    }

    private void reset() {
        Snapshot defaults = Snapshot.DEFAULTS;
        subtitles.setValue(defaults.subtitlesEnabled());
        subtitleLanguage.setValue(defaults.subtitleLanguage());
        dialogue.setValue(defaults.dialogueEnabled());
        voiceLanguage.setValue(defaults.voiceLanguage());
    }

    private void save() {
        try {
            preferences.save(choices());
        } catch (IOException exception) {
            LOGGER.warn("Could not save cutscene preferences", exception);
            saveFailed = true;
            return;
        }
        onClose();
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, top, 0xFFFFFF);
        graphics.drawCenteredString(font, text("cutscenes"), width / 2, top + 15, 0xFFFFFF);
        MultiLineLabel.create(font, text("track_help"), contentWidth)
                .renderCentered(graphics, width / 2, top + 29, 10, 0xCCCCCC);
        MultiLineLabel.create(font, text(saveFailed ? "save_failed" : "save_help"), contentWidth)
                .renderCentered(graphics, width / 2, top + 175, 10, saveFailed ? 0xFFAAAA : 0xCCCCCC);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private static Component text(String key) {
        return Component.translatable("screen.racmc.settings." + key);
    }
}
