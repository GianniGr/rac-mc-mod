package com.github.giannigr.racmc.presentation.client.settings;

import com.github.giannigr.racmc.presentation.client.settings.CutscenePreferences.LanguagePreference;
import com.github.giannigr.racmc.presentation.client.settings.RacClientPreferences.Snapshot;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.MultiLineLabel;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;

final class RacSettingsScreen extends Screen {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int BUTTON_HEIGHT = 20;
    private static final int ROW_HEIGHT = 24;
    private static final int CONTENT_HEIGHT = 216;
    private static final int MAX_WIDTH = 300;

    private final Screen parent;
    private final RacPreferenceStore preferences;
    private Section section = Section.CUTSCENES;
    private CutscenePreferences.Snapshot cutsceneDraft;
    private boolean reducedCameraMotion;
    private boolean boltHudVisible;
    private Runnable captureDraft = () -> {};
    private Runnable resetDraft;
    private CycleButton<?> firstControl;
    private boolean saveFailed;
    private int top;
    private int contentWidth;

    RacSettingsScreen(Screen parent, RacPreferenceStore preferences) {
        super(text("title"));
        this.parent = parent;
        this.preferences = preferences;
        Snapshot saved = preferences.snapshot();
        cutsceneDraft = saved.cutscenes();
        reducedCameraMotion = saved.reducedCameraMotion();
        boltHudVisible = saved.boltHudVisible();
    }

    @Override
    protected void init() {
        // Preserve the outgoing widgets' choices on both resize and section changes.
        captureDraft.run();
        top = Math.max(4, (height - CONTENT_HEIGHT) / 2);
        contentWidth = Math.min(MAX_WIDTH, width - 16);
        int left = (width - contentWidth) / 2;
        int sideWidth = (contentWidth - 8) / 4;
        addSectionButton(Section.CUTSCENES, left, sideWidth);
        addSectionButton(Section.CAMERA, left + sideWidth + 4, contentWidth - 2 * sideWidth - 8);
        addSectionButton(Section.HUD, left + contentWidth - sideWidth, sideWidth);

        int row = top + 64;
        switch (section) {
            case CUTSCENES -> addCutsceneControls(left, row);
            case CAMERA -> {
                var button = addToggle(left, row, "reduced_camera_motion", reducedCameraMotion);
                firstControl = button;
                captureDraft = () -> reducedCameraMotion = button.getValue();
                resetDraft = () -> button.setValue(Snapshot.DEFAULTS.reducedCameraMotion());
            }
            case HUD -> {
                var button = addToggle(left, row, "bolt_hud_visible", boltHudVisible);
                firstControl = button;
                captureDraft = () -> boltHudVisible = button.getValue();
                resetDraft = () -> button.setValue(Snapshot.DEFAULTS.boltHudVisible());
            }
        }

        int buttonWidth = (contentWidth - 8) / 3;
        addRenderableWidget(Button.builder(text("reset"), button -> resetDraft.run())
                .tooltip(Tooltip.create(text("reset_help")))
                .bounds(left, top + 162, buttonWidth, BUTTON_HEIGHT).build());
        addRenderableWidget(Button.builder(text("save"), button -> {
            if (saveDraft()) onClose();
        }).bounds(width / 2 - buttonWidth / 2, top + 162, buttonWidth, BUTTON_HEIGHT).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), button -> onClose())
                .bounds(left + contentWidth - buttonWidth, top + 162, buttonWidth, BUTTON_HEIGHT).build());
    }

    @Override
    protected void setInitialFocus() {
        if (firstControl != null) setInitialFocus(firstControl);
    }

    @Override
    public void setFocused(GuiEventListener listener) {
        // A mouse click can rebuild the screen before vanilla focuses the pressed tab.
        if (listener == null || children().contains(listener)) super.setFocused(listener);
    }

    private void addSectionButton(Section target, int left, int width) {
        var button = addRenderableWidget(Button.builder(text(target.label), pressed -> {
            section = target;
            rebuildWidgets();
        }).bounds(left, top + 15, width, BUTTON_HEIGHT).build());
        button.active = section != target;
    }

    private void addCutsceneControls(int left, int row) {
        var subtitles = addToggle(left, row, "subtitles", cutsceneDraft.subtitlesEnabled());
        firstControl = subtitles;
        var subtitleLanguage = addLanguageButton(left, row + ROW_HEIGHT, "subtitle_language",
                cutsceneDraft.subtitleLanguage());
        var dialogue = addToggle(left, row + 2 * ROW_HEIGHT, "dialogue", cutsceneDraft.dialogueEnabled());
        var voiceLanguage = addLanguageButton(left, row + 3 * ROW_HEIGHT, "voice_language",
                cutsceneDraft.voiceLanguage());
        captureDraft = () -> cutsceneDraft = new CutscenePreferences.Snapshot(subtitles.getValue(),
                subtitleLanguage.getValue(), dialogue.getValue(), voiceLanguage.getValue());
        resetDraft = () -> {
            var defaults = CutscenePreferences.Snapshot.DEFAULTS;
            subtitles.setValue(defaults.subtitlesEnabled());
            subtitleLanguage.setValue(defaults.subtitleLanguage());
            dialogue.setValue(defaults.dialogueEnabled());
            voiceLanguage.setValue(defaults.voiceLanguage());
        };
    }

    private CycleButton<Boolean> addToggle(int left, int row, String label, boolean initial) {
        return addRenderableWidget(CycleButton.onOffBuilder(initial)
                .create(left, row, contentWidth, BUTTON_HEIGHT, text(label)));
    }

    private CycleButton<LanguagePreference> addLanguageButton(int left, int row, String label,
                                                               LanguagePreference initial) {
        return addRenderableWidget(CycleButton.<LanguagePreference>builder(language -> text("language." + language.id()))
                .withValues(LanguagePreference.values()).withInitialValue(initial)
                .create(left, row, contentWidth, BUTTON_HEIGHT, text(label)));
    }

    boolean saveDraft() {
        captureDraft.run();
        try {
            preferences.save(new Snapshot(cutsceneDraft, reducedCameraMotion, boltHudVisible));
            return true;
        } catch (IOException exception) {
            LOGGER.warn("Could not save client preferences", exception);
            saveFailed = true;
            return false;
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, top, 0xFFFFFF);
        MultiLineLabel.create(font, text(section.help), contentWidth)
                .renderCentered(graphics, width / 2, top + 41, 10, 0xCCCCCC);
        MultiLineLabel.create(font, text(saveFailed ? "save_failed" : "save_help"), contentWidth)
                .renderCentered(graphics, width / 2, top + 189, 10, saveFailed ? 0xFFAAAA : 0xCCCCCC);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private static Component text(String key) {
        return Component.translatable("screen.racmc.settings." + key);
    }

    private enum Section {
        CUTSCENES("cutscenes", "track_help"),
        CAMERA("camera", "camera_help"),
        HUD("hud", "hud_help");

        private final String label;
        private final String help;

        Section(String label, String help) {
            this.label = label;
            this.help = help;
        }
    }
}
