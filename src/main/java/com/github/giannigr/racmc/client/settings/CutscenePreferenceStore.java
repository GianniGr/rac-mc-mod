package com.github.giannigr.racmc.client.settings;

import com.github.giannigr.racmc.client.settings.CutscenePreferences.LanguagePreference;
import com.github.giannigr.racmc.client.settings.CutscenePreferences.Snapshot;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import org.slf4j.Logger;

final class CutscenePreferenceStore {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String SUBTITLES_ENABLED = "subtitlesEnabled";
    private static final String SUBTITLE_LANGUAGE = "subtitleLanguage";
    private static final String DIALOGUE_ENABLED = "dialogueEnabled";
    private static final String VOICE_LANGUAGE = "voiceLanguage";

    private final Path file;
    private volatile Snapshot saved;

    CutscenePreferenceStore(Path file) {
        this.file = file;
        saved = load(file);
    }

    Snapshot snapshot() {
        return saved;
    }

    synchronized void save(Snapshot choices) throws IOException {
        Properties properties = new Properties();
        properties.setProperty(SUBTITLES_ENABLED, Boolean.toString(choices.subtitlesEnabled()));
        properties.setProperty(SUBTITLE_LANGUAGE, choices.subtitleLanguage().id());
        properties.setProperty(DIALOGUE_ENABLED, Boolean.toString(choices.dialogueEnabled()));
        properties.setProperty(VOICE_LANGUAGE, choices.voiceLanguage().id());

        Path directory = Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(directory, "racmc-cutscenes-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temporary)) {
                properties.store(writer, "Ratchet & Clank: Getting Wood client cutscene preferences");
            }
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            saved = choices;
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static Snapshot load(Path file) {
        Properties properties = new Properties();
        try (var reader = Files.newBufferedReader(file)) {
            reader.mark(1);
            if (reader.read() != '\uFEFF') {
                reader.reset();
            }
            properties.load(reader);
            return new Snapshot(
                    enabled(properties, SUBTITLES_ENABLED),
                    LanguagePreference.fromId(properties.getProperty(SUBTITLE_LANGUAGE, "").strip()),
                    enabled(properties, DIALOGUE_ENABLED),
                    LanguagePreference.fromId(properties.getProperty(VOICE_LANGUAGE, "").strip()));
        } catch (NoSuchFileException ignored) {
            return Snapshot.DEFAULTS;
        } catch (IOException | IllegalArgumentException exception) {
            LOGGER.warn("Could not read cutscene preferences from {}; using defaults", file, exception);
            return Snapshot.DEFAULTS;
        }
    }

    private static boolean enabled(Properties properties, String key) {
        // The default is on, including when a partial or older file has no valid value.
        return !properties.getProperty(key, "").strip().equalsIgnoreCase("false");
    }
}
