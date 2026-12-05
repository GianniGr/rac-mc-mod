package com.github.giannigr.racmc.games.rac1.asset.storyscene;

import java.util.Locale;
import java.util.Set;

/** Subtitle order; speech has an unused slot after English. */
public enum StorySceneLanguage {
    ENGLISH, FRENCH, GERMAN, SPANISH, ITALIAN;

    int speechSlot() {
        return this == ENGLISH ? 0 : ordinal() + 1;
    }

    /** A missing track falls back to English only, never to an unrelated translation. */
    StorySceneLanguage availableOrEnglish(Set<StorySceneLanguage> available) {
        if (available.contains(this)) return this;
        return available.contains(ENGLISH) ? ENGLISH : null;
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
