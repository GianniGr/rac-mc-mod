package com.github.giannigr.racmc.presentation.client.settings;

import com.github.giannigr.racmc.presentation.client.settings.CutscenePreferences.LanguagePreference;
import com.github.giannigr.racmc.presentation.client.settings.RacClientPreferences.Snapshot;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import org.slf4j.Logger;

final class RacPreferenceStore {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String SUBTITLES_ENABLED = "subtitlesEnabled";
    private static final String SUBTITLE_LANGUAGE = "subtitleLanguage";
    private static final String DIALOGUE_ENABLED = "dialogueEnabled";
    private static final String VOICE_LANGUAGE = "voiceLanguage";
    private static final String REDUCED_CAMERA_MOTION = "reducedCameraMotion";
    private static final String BOLT_HUD_VISIBLE = "boltHudVisible";

    private final Path file;
    private volatile Snapshot saved;

    RacPreferenceStore(Path file) {
        this.file = file;
        saved = load(file);
    }

    Snapshot snapshot() {
        return saved;
    }

    synchronized void save(Snapshot choices) throws IOException {
        Properties properties = new Properties();
        var cutscenes = choices.cutscenes();
        properties.setProperty(SUBTITLES_ENABLED, Boolean.toString(cutscenes.subtitlesEnabled()));
        properties.setProperty(SUBTITLE_LANGUAGE, cutscenes.subtitleLanguage().id());
        properties.setProperty(DIALOGUE_ENABLED, Boolean.toString(cutscenes.dialogueEnabled()));
        properties.setProperty(VOICE_LANGUAGE, cutscenes.voiceLanguage().id());
        properties.setProperty(REDUCED_CAMERA_MOTION, Boolean.toString(choices.reducedCameraMotion()));
        properties.setProperty(BOLT_HUD_VISIBLE, Boolean.toString(choices.boltHudVisible()));

        Path directory = Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(directory, "racmc-cutscenes-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temporary)) {
                properties.store(writer, "Ratchet & Clank: Getting Wood client preferences");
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
            var cutscenes = new CutscenePreferences.Snapshot(
                    booleanValue(properties, SUBTITLES_ENABLED, true),
                    LanguagePreference.fromId(properties.getProperty(SUBTITLE_LANGUAGE, "").strip()),
                    booleanValue(properties, DIALOGUE_ENABLED, true),
                    LanguagePreference.fromId(properties.getProperty(VOICE_LANGUAGE, "").strip()));
            return new Snapshot(cutscenes,
                    booleanValue(properties, REDUCED_CAMERA_MOTION, Snapshot.DEFAULTS.reducedCameraMotion()),
                    booleanValue(properties, BOLT_HUD_VISIBLE, Snapshot.DEFAULTS.boltHudVisible()));
        } catch (NoSuchFileException ignored) {
            return Snapshot.DEFAULTS;
        } catch (IOException | IllegalArgumentException exception) {
            LOGGER.warn("Could not read client preferences from {}; using defaults", file, exception);
            return Snapshot.DEFAULTS;
        }
    }

    private static boolean booleanValue(Properties properties, String key, boolean fallback) {
        String value = properties.getProperty(key, "").strip();
        if (value.equalsIgnoreCase("true")) return true;
        if (value.equalsIgnoreCase("false")) return false;
        return fallback;
    }
}
