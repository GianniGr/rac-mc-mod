package com.github.giannigr.racmc.presentation.client.shipmap.media;

import com.github.giannigr.racmc.games.rac1.asset.shipmap.GalacticMapAudio.Cue;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GalacticMapPresentationTest {
    @Test
    void openWaitsForPresentationAndOnlyActualCursorChangesSound() {
        var played = new ArrayList<Cue>();
        var cues = new GalacticMapCues();
        cues.presented(played::add);
        cues.requestOpen();
        cues.requestOpen();
        cues.select(1, played::add);
        cues.select(2, played::add);
        assertTrue(played.isEmpty(), "Preparation and selection before the first frame are silent");
        cues.seed(2);
        cues.presented(played::add);
        cues.requestOpen();
        cues.presented(played::add);
        cues.select(2, played::add);
        cues.select(3, played::add);
        cues.select(2, played::add);
        assertEquals(List.of(Cue.OPEN, Cue.CURSOR, Cue.CURSOR), played);
    }

    @Test
    void initialSeedIsSilentAndAnAbandonedRequestDoesNotCarryToReopen() {
        var played = new ArrayList<Cue>();
        var abandoned = new GalacticMapCues();
        abandoned.requestOpen();
        var reopened = new GalacticMapCues();
        reopened.presented(played::add);
        assertTrue(played.isEmpty());
        reopened.requestOpen();
        reopened.seed(1);
        reopened.presented(played::add);
        reopened.select(1, played::add);
        reopened.seed(2);
        reopened.select(2, played::add);
        assertEquals(List.of(Cue.OPEN, Cue.CURSOR), played);
    }

    @Test
    void fitPreservesNativeAspectWithWideAndNarrowWindows() {
        var wide = GalacticMapRenderer.Viewport.fit(1500, 832, 512, 416);
        assertEquals(2, wide.scale());
        assertEquals(238, wide.left());
        assertEquals(0, wide.top());
        var narrow = GalacticMapRenderer.Viewport.fit(256, 400, 512, 448);
        assertEquals(0.5, narrow.scale());
        assertEquals(0, narrow.left());
        assertEquals(88, narrow.top());
    }

    @Test
    void listScrollKeepsBothSelectedLinesInViewIncludingTheEnds() {
        int height = 227;
        int bottom = GalacticMapRenderer.visibleScroll(0, height, 18, 17);
        assertEquals(355, bottom);
        assertEquals(0, GalacticMapRenderer.visibleScroll(bottom, height, 18, 0));
        int middle = GalacticMapRenderer.visibleScroll(0, height, 18, 9);
        assertEquals(99, middle);
        assertEquals(middle, GalacticMapRenderer.visibleScroll(middle, height, 18, 8));
    }
}
