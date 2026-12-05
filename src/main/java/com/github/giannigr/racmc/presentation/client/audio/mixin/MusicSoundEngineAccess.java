package com.github.giannigr.racmc.presentation.client.audio.mixin;

import com.google.common.collect.Multimap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.sounds.SoundSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SoundEngine.class)
public interface MusicSoundEngineAccess {
    @Accessor("instanceToChannel") Map<SoundInstance, ChannelAccess.ChannelHandle> racmc$musicChannels();
    @Accessor("instanceBySource") Multimap<SoundSource, SoundInstance> racmc$musicBySource();
    @Accessor("soundDeleteTime") Map<SoundInstance, Integer> racmc$musicDeleteTimes();
    @Accessor("tickingSounds") List<TickableSoundInstance> racmc$tickingMusic();
    @Accessor("channelAccess") ChannelAccess racmc$channelAccess();
}
