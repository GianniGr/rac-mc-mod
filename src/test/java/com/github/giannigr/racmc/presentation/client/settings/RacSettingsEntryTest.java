package com.github.giannigr.racmc.presentation.client.settings;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.presentation.client.settings.CutscenePreferences.LanguagePreference;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RacSettingsEntryTest {
    @TempDir
    Path directory;

    @Test
    void dedicatedFmlDoesNotRegisterTheClientConfigFactory() {
        Mod entry = RacSettingsRegistration.class.getAnnotation(Mod.class);
        assertEquals(RacMcConstants.MOD_ID, entry.value());
        assertArrayEquals(new Dist[] {Dist.CLIENT}, entry.dist());

        assertEquals(Dist.DEDICATED_SERVER, FMLLoader.getDist());
        var container = ModList.get().getModContainerById(RacMcConstants.MOD_ID).orElseThrow();
        assertTrue(IConfigScreenFactory.getForMod(container.getModInfo()).isEmpty());
    }

    @Test
    void clientEntryRegistersAFactoryThatCreatesTheSettingsScreen() {
        var loadedMod = ModList.get().getModContainerById(RacMcConstants.MOD_ID).orElseThrow();
        // Model the client entry in an isolated container without mutating the server-loaded mod.
        var container = new ModContainer(loadedMod.getModInfo()) {
            @Override
            public IEventBus getEventBus() {
                return loadedMod.getEventBus();
            }
        };
        new RacSettingsRegistration(container);
        var factory = container.getCustomExtension(IConfigScreenFactory.class).orElseThrow();
        Screen parent = new Screen(Component.literal("Mods")) {};
        Screen screen = factory.createScreen(container, parent);
        assertInstanceOf(RacSettingsScreen.class, screen);
        assertLabelKey("screen.racmc.settings.title", screen.getTitle());
    }

    @Test
    void vanillaControlsExposeIndependentDraftChoicesAndResetDoesNotSave() {
        Path file = directory.resolve("racmc-cutscenes.properties");
        RacPreferenceStore store = new RacPreferenceStore(file);
        RacSettingsScreen screen = new RacSettingsScreen(null, store);
        screen.width = 320;
        screen.height = 240;
        screen.init();
        var widgets = screen.children();
        assertEquals(10, widgets.size());
        CycleButton<?> subtitles = assertInstanceOf(CycleButton.class, widgets.get(3));
        CycleButton<?> textLanguage = assertInstanceOf(CycleButton.class, widgets.get(4));
        CycleButton<?> dialogue = assertInstanceOf(CycleButton.class, widgets.get(5));
        CycleButton<?> voiceLanguage = assertInstanceOf(CycleButton.class, widgets.get(6));
        Button reset = assertInstanceOf(Button.class, widgets.get(7));
        assertCycleLabel("subtitles", "options.on", subtitles);
        assertCycleLabel("subtitle_language", "screen.racmc.settings.language.follow_minecraft", textLanguage);
        assertCycleLabel("dialogue", "options.on", dialogue);
        assertCycleLabel("voice_language", "screen.racmc.settings.language.follow_minecraft", voiceLanguage);
        assertLabelKey("screen.racmc.settings.reset", reset.getMessage());
        assertLabelKey("screen.racmc.settings.save", assertInstanceOf(Button.class, widgets.get(8)).getMessage());
        assertLabelKey("gui.cancel", assertInstanceOf(Button.class, widgets.get(9)).getMessage());

        advance(subtitles);
        assertEquals(false, subtitles.getValue());
        assertEquals(true, dialogue.getValue());
        advance(dialogue);
        advance(subtitles);
        assertEquals(true, subtitles.getValue());
        assertEquals(false, dialogue.getValue());

        for (LanguagePreference language : LanguagePreference.values()) {
            assertEquals(language, textLanguage.getValue());
            assertEquals(LanguagePreference.FOLLOW_MINECRAFT, voiceLanguage.getValue());
            advance(textLanguage);
        }
        assertEquals(LanguagePreference.FOLLOW_MINECRAFT, textLanguage.getValue());
        advance(textLanguage);
        advance(voiceLanguage);
        advance(voiceLanguage);
        assertEquals(LanguagePreference.ENGLISH, textLanguage.getValue());
        assertEquals(LanguagePreference.FRENCH, voiceLanguage.getValue());

        reset.onPress();
        assertEquals(true, subtitles.getValue());
        assertEquals(true, dialogue.getValue());
        assertEquals(LanguagePreference.FOLLOW_MINECRAFT, textLanguage.getValue());
        assertEquals(LanguagePreference.FOLLOW_MINECRAFT, voiceLanguage.getValue());
        assertEquals(RacClientPreferences.Snapshot.DEFAULTS, store.snapshot());
        assertFalse(Files.exists(file));
    }

    @Test
    void cameraAndHudSectionsRetainIndependentDraftsAndSaveTogether() {
        Path file = directory.resolve("racmc-cutscenes.properties");
        RacPreferenceStore store = new RacPreferenceStore(file);
        RacSettingsScreen screen = new RacSettingsScreen(null, store);
        screen.width = 320;
        screen.height = 240;
        screen.init();
        advance(assertInstanceOf(CycleButton.class, screen.children().get(3)));

        pressSection(screen, 1, "camera");
        var camera = assertInstanceOf(CycleButton.class, screen.children().get(3));
        assertCycleLabel("reduced_camera_motion", "options.off", camera);
        advance(camera);

        pressSection(screen, 2, "hud");
        var hud = assertInstanceOf(CycleButton.class, screen.children().get(3));
        assertCycleLabel("bolt_hud_visible", "options.on", hud);
        advance(hud);
        assertFalse(Files.exists(file));
        assertEquals(RacClientPreferences.Snapshot.DEFAULTS, store.snapshot());

        pressSection(screen, 1, "camera");
        camera = assertInstanceOf(CycleButton.class, screen.children().get(3));
        assertCycleLabel("reduced_camera_motion", "options.on", camera);
        assertTrue(screen.saveDraft());
        var saved = new RacPreferenceStore(file).snapshot();
        assertTrue(saved.reducedCameraMotion());
        assertFalse(saved.boltHudVisible());
        assertFalse(saved.cutscenes().subtitlesEnabled());

        assertInstanceOf(Button.class, screen.children().get(4)).onPress();
        assertEquals(saved, store.snapshot());
        assertTrue(screen.saveDraft());
        var reset = new RacPreferenceStore(file).snapshot();
        assertFalse(reset.reducedCameraMotion());
        assertFalse(reset.boltHudVisible());
        assertEquals(saved.cutscenes(), reset.cutscenes());
    }

    private static void pressSection(RacSettingsScreen screen, int index, String label) {
        Button section = assertInstanceOf(Button.class, screen.children().get(index));
        assertTrue(section.active);
        assertLabelKey("screen.racmc.settings." + label, section.getMessage());
        section.onPress();
        assertFalse(assertInstanceOf(Button.class, screen.children().get(index)).active);
        assertEquals(7, screen.children().size());
        screen.setFocused(section); // ContainerEventHandler writes focus after the mouse press returns.
        assertSame(screen.children().get(3), screen.getFocused());
    }

    @Test
    void englishResourceProvidesTheSettingsLabels() throws IOException {
        Path file = Path.of(System.getProperty("racmc.projectDir"), "src/main/resources/assets/racmc/lang/en_us.json");
        try (var reader = Files.newBufferedReader(file)) {
            var labels = JsonParser.parseReader(reader).getAsJsonObject();
            String prefix = "screen.racmc.settings.";
            assertEquals("RaC Settings", labels.get(prefix + "title").getAsString());
            assertEquals("Cutscenes", labels.get(prefix + "cutscenes").getAsString());
            assertEquals("Camera & Accessibility", labels.get(prefix + "camera").getAsString());
            assertEquals("Reduced Camera Motion", labels.get(prefix + "reduced_camera_motion").getAsString());
            assertEquals("HUD", labels.get(prefix + "hud").getAsString());
            assertEquals("Show Bolt HUD", labels.get(prefix + "bolt_hud_visible").getAsString());
            assertEquals("Subtitles", labels.get(prefix + "subtitles").getAsString());
            assertEquals("Subtitle Language", labels.get(prefix + "subtitle_language").getAsString());
            assertEquals("Cutscene Dialogue", labels.get(prefix + "dialogue").getAsString());
            assertEquals("Voice Language", labels.get(prefix + "voice_language").getAsString());
            assertEquals("Follow Minecraft", labels.get(prefix + "language.follow_minecraft").getAsString());
            assertEquals("English", labels.get(prefix + "language.en").getAsString());
            assertEquals("French", labels.get(prefix + "language.fr").getAsString());
            assertEquals("German", labels.get(prefix + "language.de").getAsString());
            assertEquals("Spanish", labels.get(prefix + "language.es").getAsString());
            assertEquals("Italian", labels.get(prefix + "language.it").getAsString());
        }
    }

    private static void advance(CycleButton<?> button) {
        // Vanilla's scroll path cycles without querying an actual GLFW window for Shift.
        assertTrue(button.mouseScrolled(0, 0, 0, -1));
    }

    private static void assertCycleLabel(String option, String value, CycleButton<?> button) {
        TranslatableContents contents = assertInstanceOf(TranslatableContents.class, button.getMessage().getContents());
        assertLabelKey("screen.racmc.settings." + option, assertInstanceOf(Component.class, contents.getArgs()[0]));
        assertLabelKey(value, assertInstanceOf(Component.class, contents.getArgs()[1]));
    }

    private static void assertLabelKey(String expected, Component message) {
        assertEquals(expected, assertInstanceOf(TranslatableContents.class, message.getContents()).getKey());
    }
}
