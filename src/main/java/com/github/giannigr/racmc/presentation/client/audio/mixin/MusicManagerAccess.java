package com.github.giannigr.racmc.presentation.client.audio.mixin;

import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.MusicManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(MusicManager.class)
public interface MusicManagerAccess {
    @Accessor("currentMusic") SoundInstance racmc$currentMusic();
    @Accessor("currentMusic") void racmc$setCurrentMusic(SoundInstance sound);
    @Accessor("nextSongDelay") void racmc$setNextSongDelay(int ticks);
}
