package com.github.giannigr.racmc.presentation.client.storyscene;

/** Audio-executor access to the mix applied to one native channel. */
public interface StorySceneChannel {
    void racmc$refreshStoryGain();
    void racmc$bindCinematicCue(Object cue, boolean attached);
}
