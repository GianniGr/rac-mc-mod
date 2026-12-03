package com.github.giannigr.racmc.client.storyscene;

/** Audio-executor access to the mix applied to one native channel. */
public interface StorySceneChannel {
    void racmc$refreshStoryGain();
    void racmc$bindStoryNarration(Object voice, boolean attached);
}
