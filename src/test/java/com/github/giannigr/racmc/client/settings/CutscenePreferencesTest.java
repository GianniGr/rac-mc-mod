package com.github.giannigr.racmc.client.settings;

import static com.github.giannigr.racmc.client.settings.CutscenePreferences.LanguagePreference.*;
import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.client.settings.CutscenePreferences.Snapshot;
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
                new CutscenePreferenceStore(file).snapshot());
        assertFalse(Files.exists(file.getParent()));
    }

    @Test
    void independentChoicesSurviveRestartAndPreviousSnapshotStaysFixed() throws IOException {
        Path file = directory.resolve("racmc").resolve("racmc-cutscenes.properties");
        CutscenePreferenceStore store = new CutscenePreferenceStore(file);
        Snapshot defaults = store.snapshot();
        Snapshot first = new Snapshot(false, FRENCH, true, ITALIAN);
        store.save(first);
        assertEquals(first, new CutscenePreferenceStore(file).snapshot());

        Snapshot second = new Snapshot(true, GERMAN, false, SPANISH);
        store.save(second);
        assertEquals(second, store.snapshot());
        assertEquals(second, new CutscenePreferenceStore(file).snapshot());
        assertEquals(new Snapshot(true, FOLLOW_MINECRAFT, true, FOLLOW_MINECRAFT), defaults);
    }

    @Test
    void oldOrInvalidFieldsDefaultIndependentlyAndRemainUntouchedUntilSave() throws IOException {
        Path file = directory.resolve("racmc-cutscenes.properties");
        String old = "\uFEFFsubtitlesEnabled= false\nvoiceLanguage=de\nunknownOldKey=true\n";
        Files.writeString(file, old);
        assertEquals(new Snapshot(false, FOLLOW_MINECRAFT, true, GERMAN),
                new CutscenePreferenceStore(file).snapshot());
        assertEquals(old, Files.readString(file));

        String invalid = "subtitlesEnabled=maybe\nsubtitleLanguage=xx\ndialogueEnabled=FALSE\nvoiceLanguage=\n";
        Files.writeString(file, invalid);
        CutscenePreferenceStore store = new CutscenePreferenceStore(file);
        assertEquals(new Snapshot(true, FOLLOW_MINECRAFT, false, FOLLOW_MINECRAFT), store.snapshot());
        assertEquals(invalid, Files.readString(file));
        store.save(Snapshot.DEFAULTS);
        assertEquals(Snapshot.DEFAULTS, new CutscenePreferenceStore(file).snapshot());
        assertNotEquals(invalid, Files.readString(file));
    }

    @Test
    void malformedFileCanBeRepairedByExplicitSave() throws IOException {
        Path file = directory.resolve("racmc-cutscenes.properties");
        String malformed = "voiceLanguage=\\uZZZZ\n";
        Files.writeString(file, malformed);
        CutscenePreferenceStore store = new CutscenePreferenceStore(file);
        assertEquals(Snapshot.DEFAULTS, store.snapshot());
        assertEquals(malformed, Files.readString(file));
        Snapshot choices = new Snapshot(true, ENGLISH, false, ITALIAN);
        store.save(choices);
        assertEquals(choices, new CutscenePreferenceStore(file).snapshot());
    }

    @Test
    void failedReplacementKeepsTheLastSnapshotAndCleansUpTemporaryFile() throws IOException {
        Path file = directory.resolve("racmc-cutscenes.properties");
        CutscenePreferenceStore store = new CutscenePreferenceStore(file);
        Files.createDirectory(file);
        Files.writeString(file.resolve("block-replacement"), "keep");
        assertThrows(IOException.class, () -> store.save(new Snapshot(false, GERMAN, false, FRENCH)));
        assertEquals(Snapshot.DEFAULTS, store.snapshot());
        assertEquals("keep", Files.readString(file.resolve("block-replacement")));
        try (var files = Files.list(directory)) {
            assertEquals(1, files.count());
        }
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
