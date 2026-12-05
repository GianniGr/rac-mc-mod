package com.github.giannigr.racmc.presentation.client.sound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Test;

class Rac1BurstPitchTest {
    private static final String HASH = "0".repeat(64);
    private static final Rac1AudioCatalog.Clip CLIP = new Rac1AudioCatalog.Clip(new byte[8], 48_000,
            new byte[32], new byte[12], new byte[40], HASH, HASH, 90, -1, 4, false);

    @Test void decoyMappingSamplesBothSignsWithinTheBendRange() {
        var random = RandomSource.create(0);
        float minimum = 1, maximum = 1;
        for (int i = 0; i < 256; i++) {
            float pitch = Rac1BurstPitch.sample(100, random);
            minimum = Math.min(minimum, pitch);
            maximum = Math.max(maximum, pitch);
        }
        assertTrue(minimum >= Math.pow(2, -1.0 / 6) && minimum < 1);
        assertTrue(maximum <= Math.pow(2, 1.0 / 6) && maximum > 1);
        assertEquals(1f, Rac1BurstPitch.sample(0, RandomSource.create(0)));
        assertThrows(IllegalArgumentException.class, () -> new Rac1AudioCatalog.OneShot(CLIP, -1));
        assertThrows(IllegalArgumentException.class, () -> new Rac1AudioCatalog.OneShot(CLIP, 101));
    }

    @Test void pcmVoiceAppliesRepeatableSeededBendAndKeepsOrdinaryPitch() {
        long seed = 4096;
        double bend = RandomSource.create(seed).nextDouble() * 2 - 1;
        float expected = (float) Math.pow(2, bend / 6);
        assertTrue(expected < 1);
        assertEquals(expected, voicePitch(seed, 100));
        assertEquals(expected, voicePitch(seed, 100));
        assertEquals(1f, voicePitch(seed, 0));
    }

    private static float voicePitch(long seed, int bend) {
        var voice = new Rac1PcmSound(ResourceLocation.withDefaultNamespace("burst_test"),
                seed, 0, 0, 0, CLIP, false, 32, SoundSource.BLOCKS, false, bend);
        try {
            voice.resolve(null);
            return voice.getPitch();
        } finally {
            voice.close();
        }
    }
}
