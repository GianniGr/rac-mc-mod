package com.github.giannigr.racmc.presentation.client.settings;

import static com.github.giannigr.racmc.presentation.client.settings.CutscenePreferences.LanguagePreference.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.presentation.client.settings.CutscenePreferences.Snapshot;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CutscenePreferencesTest {
    @TempDir
    Path directory;

    @Test
    void missingFileUsesDefaultsWithoutWriting() {
        Path file = directory.resolve("racmc").resolve("racmc-cutscenes.properties");
        assertEquals(new Snapshot(true, FOLLOW_MINECRAFT, true, FOLLOW_MINECRAFT),
                new RacPreferenceStore(file).snapshot().cutscenes());
        assertFalse(Files.exists(file.getParent()));
    }

    @Test
    void independentChoicesSurviveRestartAndPreviousSnapshotStaysFixed() throws IOException {
        Path file = directory.resolve("racmc").resolve("racmc-cutscenes.properties");
        RacPreferenceStore store = new RacPreferenceStore(file);
        Snapshot defaults = store.snapshot().cutscenes();
        Snapshot first = new Snapshot(false, FRENCH, true, ITALIAN);
        store.save(withDefaultPresentation(first));
        assertEquals(first, new RacPreferenceStore(file).snapshot().cutscenes());

        Snapshot second = new Snapshot(true, GERMAN, false, SPANISH);
        store.save(withDefaultPresentation(second));
        assertEquals(second, store.snapshot().cutscenes());
        assertEquals(second, new RacPreferenceStore(file).snapshot().cutscenes());
        assertEquals(new Snapshot(true, FOLLOW_MINECRAFT, true, FOLLOW_MINECRAFT), defaults);
    }

    @Test
    void oldOrInvalidFieldsDefaultIndependentlyAndRemainUntouchedUntilSave() throws IOException {
        Path file = directory.resolve("racmc-cutscenes.properties");
        String old = "\uFEFFsubtitlesEnabled= false\nvoiceLanguage=de\nunknownOldKey=true\n";
        Files.writeString(file, old);
        assertEquals(new Snapshot(false, FOLLOW_MINECRAFT, true, GERMAN),
                new RacPreferenceStore(file).snapshot().cutscenes());
        assertEquals(old, Files.readString(file));

        String invalid = "subtitlesEnabled=maybe\nsubtitleLanguage=xx\ndialogueEnabled=FALSE\nvoiceLanguage=\n";
        Files.writeString(file, invalid);
        RacPreferenceStore store = new RacPreferenceStore(file);
        assertEquals(new Snapshot(true, FOLLOW_MINECRAFT, false, FOLLOW_MINECRAFT), store.snapshot().cutscenes());
        assertEquals(invalid, Files.readString(file));
        store.save(RacClientPreferences.Snapshot.DEFAULTS);
        assertEquals(RacClientPreferences.Snapshot.DEFAULTS, new RacPreferenceStore(file).snapshot());
        assertNotEquals(invalid, Files.readString(file));
    }

    @Test
    void malformedFileCanBeRepairedByExplicitSave() throws IOException {
        Path file = directory.resolve("racmc-cutscenes.properties");
        String malformed = "voiceLanguage=\\uZZZZ\n";
        Files.writeString(file, malformed);
        RacPreferenceStore store = new RacPreferenceStore(file);
        assertEquals(RacClientPreferences.Snapshot.DEFAULTS, store.snapshot());
        assertEquals(malformed, Files.readString(file));
        Snapshot choices = new Snapshot(true, ENGLISH, false, ITALIAN);
        store.save(withDefaultPresentation(choices));
        assertEquals(choices, new RacPreferenceStore(file).snapshot().cutscenes());
    }

    @Test
    void failedReplacementKeepsTheLastSnapshotAndCleansUpTemporaryFile() throws IOException {
        Path file = directory.resolve("racmc-cutscenes.properties");
        RacPreferenceStore store = new RacPreferenceStore(file);
        Files.createDirectory(file);
        Files.writeString(file.resolve("block-replacement"), "keep");
        var choices = new RacClientPreferences.Snapshot(new Snapshot(false, GERMAN, false, FRENCH), true, false);
        assertThrows(IOException.class, () -> store.save(choices));
        assertEquals(RacClientPreferences.Snapshot.DEFAULTS, store.snapshot());
        assertEquals("keep", Files.readString(file.resolve("block-replacement")));
        try (var files = Files.list(directory)) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void presentationChoicesDefaultIndependentlyAndPublishOnSave() throws IOException {
        Path file = directory.resolve("racmc-cutscenes.properties");
        String old = "\uFEFFsubtitlesEnabled=false\nvoiceLanguage=de\n";
        Files.writeString(file, old);
        RacPreferenceStore store = new RacPreferenceStore(file);
        var original = store.snapshot();
        assertFalse(original.reducedCameraMotion());
        assertTrue(original.boltHudVisible());
        assertEquals(old, Files.readString(file));

        var hidden = new RacClientPreferences.Snapshot(original.cutscenes(), original.reducedCameraMotion(), false);
        store.save(hidden);
        assertEquals(hidden, store.snapshot());
        assertEquals(hidden, new RacPreferenceStore(file).snapshot());
        var reduced = new RacClientPreferences.Snapshot(hidden.cutscenes(), true, false);
        store.save(reduced);
        assertEquals(reduced, store.snapshot());
        assertEquals(reduced, new RacPreferenceStore(file).snapshot());
        assertTrue(original.boltHudVisible());
        assertFalse(original.cutscenes().subtitlesEnabled());
        assertEquals(GERMAN, reduced.cutscenes().voiceLanguage());

        Files.writeString(file, "reducedCameraMotion=invalid\nboltHudVisible= FALSE\n");
        var validHud = new RacPreferenceStore(file).snapshot();
        assertFalse(validHud.reducedCameraMotion());
        assertFalse(validHud.boltHudVisible());
        Files.writeString(file, "reducedCameraMotion= TRUE\nboltHudVisible=invalid\n");
        var validCamera = new RacPreferenceStore(file).snapshot();
        assertTrue(validCamera.reducedCameraMotion());
        assertTrue(validCamera.boltHudVisible());
    }

    private static RacClientPreferences.Snapshot withDefaultPresentation(Snapshot cutscenes) {
        return new RacClientPreferences.Snapshot(cutscenes, false, true);
    }

    @Test
    void followMinecraftResolvesBaseLanguageAndLeavesUnknownLocalesToPlayback() {
        assertEquals(Optional.of("en"), FOLLOW_MINECRAFT.requestedLanguageCode("en_us"));
        assertEquals(Optional.of("fr"), FOLLOW_MINECRAFT.requestedLanguageCode("fr_ca"));
        assertEquals(Optional.of("de"), FOLLOW_MINECRAFT.requestedLanguageCode("de"));
        assertEquals(Optional.of("es"), FOLLOW_MINECRAFT.requestedLanguageCode("ES-MX"));
        assertEquals(Optional.of("it"), FOLLOW_MINECRAFT.requestedLanguageCode("it_it"));
        assertEquals(Optional.empty(), FOLLOW_MINECRAFT.requestedLanguageCode("ja_jp"));
        assertEquals(Optional.empty(), FOLLOW_MINECRAFT.requestedLanguageCode(""));
        assertEquals(Optional.empty(), FOLLOW_MINECRAFT.requestedLanguageCode(null));
        assertEquals(Optional.of("it"), ITALIAN.requestedLanguageCode("en_us"));
        assertEquals(Optional.of("fr"), FRENCH.requestedLanguageCode(null));
    }
}
