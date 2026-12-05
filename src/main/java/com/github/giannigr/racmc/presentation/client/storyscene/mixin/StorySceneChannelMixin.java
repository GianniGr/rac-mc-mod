package com.github.giannigr.racmc.presentation.client.storyscene.mixin;

import com.github.giannigr.racmc.presentation.client.storyscene.StorySceneAudio;
import com.github.giannigr.racmc.presentation.client.storyscene.StorySceneChannel;
import com.mojang.blaze3d.audio.Channel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Channel.class)
abstract class StorySceneChannelMixin implements StorySceneChannel {
    @Shadow public abstract void setVolume(float volume);
    @Unique private float racmc$requestedStoryGain = 1;
    @Unique private Object racmc$cinematicCue;
    @Unique private boolean racmc$storyAttached;

    @ModifyVariable(method = "setVolume", at = @At("HEAD"), argsOnly = true)
    private float racmc$applyStoryMix(float requested) {
        racmc$requestedStoryGain = requested;
        if (racmc$cinematicCue != null && !racmc$storyAttached) return 0;
        return StorySceneAudio.effectiveGain(requested, racmc$cinematicCue);
    }

    @Inject(method = "play", at = @At("HEAD"))
    private void racmc$startWithCurrentMix(CallbackInfo callback) {
        // Decoder completion may follow a scene opening, closing, or engine reload.
        racmc$refreshStoryGain();
    }

    @Override public void racmc$refreshStoryGain() {
        setVolume(racmc$requestedStoryGain);
    }

    @Override public void racmc$bindCinematicCue(Object cue, boolean attached) {
        racmc$cinematicCue = cue;
        racmc$storyAttached = attached;
        racmc$refreshStoryGain();
    }
}
