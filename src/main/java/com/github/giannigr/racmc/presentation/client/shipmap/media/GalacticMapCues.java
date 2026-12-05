package com.github.giannigr.racmc.presentation.client.shipmap.media;

import com.github.giannigr.racmc.games.rac1.asset.shipmap.GalacticMapAudio.Cue;
import java.util.function.Consumer;

/** Audio follows an actual presentation and a change of destination, not input events. */
final class GalacticMapCues {
    private boolean openRequested;
    private boolean opened;
    private int selected = -1;

    void requestOpen() {
        openRequested = true;
    }

    void presented(Consumer<Cue> play) {
        if (openRequested && !opened) {
            opened = true;
            play.accept(Cue.OPEN);
        }
    }

    void seed(int id) {
        if (selected == -1) selected = id;
    }

    void select(int id, Consumer<Cue> play) {
        int previous = selected;
        selected = id;
        if (opened && previous != -1 && previous != id) play.accept(Cue.CURSOR);
    }
}
