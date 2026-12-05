package com.github.giannigr.racmc.presentation.client.storyscene;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.github.giannigr.racmc.games.rac1.asset.storyscene.StorySceneImporter.TrackSelection;
import com.github.giannigr.racmc.games.rac1.asset.storyscene.StorySceneLanguage;
import com.github.giannigr.racmc.presentation.client.settings.CutscenePreferences.LanguagePreference;
import com.github.giannigr.racmc.presentation.client.settings.CutscenePreferences.Snapshot;
import org.junit.jupiter.api.Test;

class StorySceneSettingsTest {
    @Test
    void defaultsFollowTheCurrentLocaleForBothTracksAndUseEnglishForAnUnrecognizedLocale() {
        assertEquals(new TrackSelection(true, StorySceneLanguage.FRENCH, true, StorySceneLanguage.FRENCH),
                StorySceneScreen.selectTracks(Snapshot.DEFAULTS, "fr_ca"));
        assertEquals(new TrackSelection(true, StorySceneLanguage.ENGLISH, true, StorySceneLanguage.ENGLISH),
                StorySceneScreen.selectTracks(Snapshot.DEFAULTS, "ja_jp"));
    }

    @Test
    void togglesAndLanguageChoicesAreIndependent() {
        var subtitlesOff = new Snapshot(false, LanguagePreference.FRENCH, true, LanguagePreference.FOLLOW_MINECRAFT);
        assertEquals(new TrackSelection(false, StorySceneLanguage.FRENCH, true, StorySceneLanguage.GERMAN),
                StorySceneScreen.selectTracks(subtitlesOff, "de_de"));

        var dialogueOff = new Snapshot(true, LanguagePreference.FOLLOW_MINECRAFT, false, LanguagePreference.ITALIAN);
        assertEquals(new TrackSelection(true, StorySceneLanguage.SPANISH, false, StorySceneLanguage.ITALIAN),
                StorySceneScreen.selectTracks(dialogueOff, "es_mx"));
        assertEquals(new TrackSelection(true, StorySceneLanguage.ENGLISH, false, StorySceneLanguage.ITALIAN),
                StorySceneScreen.selectTracks(dialogueOff, "ja_jp"));
    }
}
