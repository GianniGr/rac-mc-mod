package com.github.giannigr.racmc.client.settings;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import net.neoforged.fml.loading.FMLPaths;

/** Client-local preferences to capture once at the start of each cutscene. */
public final class CutscenePreferences {
    private CutscenePreferences() {}

    /** Returns the last successfully saved choices, or the startup defaults for missing values. */
    public static Snapshot snapshot() {
        return store().snapshot();
    }

    static CutscenePreferenceStore store() {
        return ClientStore.INSTANCE;
    }

    // Neither loading a snapshot value type nor registering the screen accesses the file.
    private static class ClientStore {
        private static final CutscenePreferenceStore INSTANCE = new CutscenePreferenceStore(
                FMLPaths.CONFIGDIR.get().resolve(RacMcConstants.MOD_ID).resolve("racmc-cutscenes.properties"));
    }

    public record Snapshot(boolean subtitlesEnabled, LanguagePreference subtitleLanguage,
                           boolean dialogueEnabled, LanguagePreference voiceLanguage) {
        public static final Snapshot DEFAULTS =
                new Snapshot(true, LanguagePreference.FOLLOW_MINECRAFT, true, LanguagePreference.FOLLOW_MINECRAFT);

        public Snapshot {
            Objects.requireNonNull(subtitleLanguage, "subtitleLanguage");
            Objects.requireNonNull(voiceLanguage, "voiceLanguage");
        }
    }

    public enum LanguagePreference {
        FOLLOW_MINECRAFT("follow_minecraft"),
        ENGLISH("en"),
        FRENCH("fr"),
        GERMAN("de"),
        SPANISH("es"),
        ITALIAN("it");

        private final String id;

        LanguagePreference(String id) {
            this.id = id;
        }

        String id() {
            return id;
        }

        static LanguagePreference fromId(String id) {
            for (LanguagePreference language : values()) {
                if (language.id.equals(id)) {
                    return language;
                }
            }
            return FOLLOW_MINECRAFT;
        }

        /**
         * Resolves the preferred track code before considering availability. Follow Minecraft
         * takes the base language of the current locale (for example, {@code fr_ca} → {@code fr}).
         * An unrecognized or missing Minecraft locale returns empty. The caller chooses any
         * per-scene fallback from verified tracks without changing the saved preference.
         */
        public Optional<String> requestedLanguageCode(String minecraftLanguageCode) {
            if (this != FOLLOW_MINECRAFT) {
                return Optional.of(id);
            }
            if (minecraftLanguageCode == null) {
                return Optional.empty();
            }
            String base = minecraftLanguageCode.strip().toLowerCase(Locale.ROOT).split("[-_]", 2)[0];
            LanguagePreference language = fromId(base);
            return language == FOLLOW_MINECRAFT ? Optional.empty() : Optional.of(language.id);
        }
    }
}
