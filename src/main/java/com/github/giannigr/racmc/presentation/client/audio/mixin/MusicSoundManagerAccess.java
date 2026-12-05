package com.github.giannigr.racmc.presentation.client.audio.mixin;

import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.client.sounds.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SoundManager.class)
public interface MusicSoundManagerAccess {
    @Accessor("soundEngine") SoundEngine racmc$soundEngine();
}
