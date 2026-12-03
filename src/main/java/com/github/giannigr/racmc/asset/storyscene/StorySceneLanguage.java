package com.github.giannigr.racmc.asset.storyscene;

import java.util.Locale;

/** Subtitle order; speech has an unused slot after English. */
public enum StorySceneLanguage {
    ENGLISH, FRENCH, GERMAN, SPANISH, ITALIAN;

    int speechSlot() {
        return this == ENGLISH ? 0 : ordinal() + 1;
    }

    public static StorySceneLanguage fromLocale(String locale) {
        String language = locale == null ? "" : locale.split("[-_]", 2)[0].toLowerCase(Locale.ROOT);
        return switch (language) {
            case "fr" -> FRENCH;
            case "de" -> GERMAN;
            case "es" -> SPANISH;
            case "it" -> ITALIAN;
            default -> ENGLISH;
        };
    }
}
