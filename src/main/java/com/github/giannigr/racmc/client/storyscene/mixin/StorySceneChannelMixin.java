package com.github.giannigr.racmc.client.storyscene.mixin;

import com.github.giannigr.racmc.client.storyscene.StorySceneAudio;
import com.github.giannigr.racmc.client.storyscene.StorySceneChannel;
import com.mojang.blaze3d.audio.Channel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(Channel.class)
abstract class StorySceneChannelMixin implements StorySceneChannel {
    @Shadow public abstract void setVolume(float volume);
    @Unique private float racmc$requestedStoryGain = 1;
    @Unique private Object racmc$storyNarration;
    @Unique private boolean racmc$storyAttached;

    @ModifyVariable(method = "setVolume", at = @At("HEAD"), argsOnly = true)
    private float racmc$applyStoryMix(float requested) {
        racmc$requestedStoryGain = requested;
        if (racmc$storyNarration != null && !racmc$storyAttached) return 0;
        return StorySceneAudio.effectiveGain(requested, racmc$storyNarration);
    }

    @Override public void racmc$refreshStoryGain() {
        setVolume(racmc$requestedStoryGain);
    }

    @Override public void racmc$bindStoryNarration(Object voice, boolean attached) {
        racmc$storyNarration = voice;
        racmc$storyAttached = attached;
        racmc$refreshStoryGain();
    }
}
