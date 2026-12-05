package com.github.giannigr.racmc.presentation.audio.level;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.presentation.client.audio.OriginalMusicSound;
import java.util.function.BooleanSupplier;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.resources.ResourceLocation;

final class NovalisMusicSound extends OriginalMusicSound implements NovalisMusicPlayback.Voice {
    static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(
            RacMcConstants.MOD_ID, "novalis_music");

    NovalisMusicSound(SoundManager manager, AudioStream source, BooleanSupplier current) {
        this(manager, ID, source, current);
    }

    NovalisMusicSound(SoundManager manager, ResourceLocation id, AudioStream source, BooleanSupplier current) {
        super(manager, id, source, current);
    }
}
