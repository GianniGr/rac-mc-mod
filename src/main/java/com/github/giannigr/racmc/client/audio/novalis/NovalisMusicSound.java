package com.github.giannigr.racmc.client.audio.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.client.audio.OriginalMusicSound;
import java.util.function.BooleanSupplier;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.resources.ResourceLocation;

final class NovalisMusicSound extends OriginalMusicSound implements NovalisMusicPlayback.Voice {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(
            RacMcConstants.MOD_ID, "novalis_music");

    NovalisMusicSound(SoundManager manager, AudioStream source, BooleanSupplier current) {
        super(manager, ID, source, current);
    }
}
