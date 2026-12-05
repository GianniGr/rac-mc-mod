package com.github.giannigr.racmc.presentation.client.audio.mixin;

import java.util.Set;
import java.util.concurrent.Executor;
import net.minecraft.client.sounds.ChannelAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ChannelAccess.class)
public interface MusicChannelAccess {
    @Accessor("executor") Executor racmc$audioExecutor();
    @Accessor("channels") Set<ChannelAccess.ChannelHandle> racmc$ownedChannels();
}
