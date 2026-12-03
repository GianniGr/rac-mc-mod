package com.github.giannigr.racmc.client.settings;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.client.settings.CutscenePreferences.LanguagePreference;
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
        CutscenePreferenceStore store = new CutscenePreferenceStore(file);
        RacSettingsScreen screen = new RacSettingsScreen(null, store);
        screen.width = 320;
        screen.height = 240;
        screen.init();
        var widgets = screen.children();
        assertEquals(7, widgets.size());
        CycleButton<?> subtitles = assertInstanceOf(CycleButton.class, widgets.get(0));
        CycleButton<?> textLanguage = assertInstanceOf(CycleButton.class, widgets.get(1));
        CycleButton<?> dialogue = assertInstanceOf(CycleButton.class, widgets.get(2));
        CycleButton<?> voiceLanguage = assertInstanceOf(CycleButton.class, widgets.get(3));
        Button reset = assertInstanceOf(Button.class, widgets.get(4));
        assertCycleLabel("subtitles", "options.on", subtitles);
        assertCycleLabel("subtitle_language", "screen.racmc.settings.language.follow_minecraft", textLanguage);
        assertCycleLabel("dialogue", "options.on", dialogue);
        assertCycleLabel("voice_language", "screen.racmc.settings.language.follow_minecraft", voiceLanguage);
        assertLabelKey("screen.racmc.settings.reset", reset.getMessage());
        assertLabelKey("screen.racmc.settings.save", assertInstanceOf(Button.class, widgets.get(5)).getMessage());
        assertLabelKey("gui.cancel", assertInstanceOf(Button.class, widgets.get(6)).getMessage());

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
        assertEquals(CutscenePreferences.Snapshot.DEFAULTS, store.snapshot());
        assertFalse(Files.exists(file));
    }

    @Test
    void englishResourceProvidesTheSettingsLabels() throws IOException {
        Path file = Path.of(System.getProperty("racmc.projectDir"), "src/main/resources/assets/racmc/lang/en_us.json");
        try (var reader = Files.newBufferedReader(file)) {
            var labels = JsonParser.parseReader(reader).getAsJsonObject();
            String prefix = "screen.racmc.settings.";
            assertEquals("RaC Settings", labels.get(prefix + "title").getAsString());
            assertEquals("Cutscenes", labels.get(prefix + "cutscenes").getAsString());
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
