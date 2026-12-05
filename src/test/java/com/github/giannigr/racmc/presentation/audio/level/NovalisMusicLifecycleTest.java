package com.github.giannigr.racmc.presentation.audio.level;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class NovalisMusicLifecycleTest {
    private static final NovalisMusicBox.Request EXTERIOR = new NovalisMusicBox.Request(0, 8);
    private static final NovalisMusicBox.Request CAVE = new NovalisMusicBox.Request(2, 6);

    @Test void exteriorRequiresAnExactCurrentWorldAndPlayer() {
        Object world = new Object();
        Object player = new Object();
        var gold = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("racmc:novalis_gold_room"));
        assertNull(NovalisMusicClient.Scope.exterior(world, player, gold, true));
        assertNull(NovalisMusicClient.Scope.exterior(world, player, Level.OVERWORLD, true));
        assertNull(NovalisMusicClient.Scope.exterior(world, player, NovalisLevel.LEVEL, false));
        assertNull(NovalisMusicClient.Scope.exterior(null, player, NovalisLevel.LEVEL, true));
        assertNull(NovalisMusicClient.Scope.exterior(world, null, NovalisLevel.LEVEL, true));
        var scope = NovalisMusicClient.Scope.exterior(world, player, NovalisLevel.LEVEL, true);
        assertNotNull(scope);
        assertTrue(scope.matches(new NovalisMusicClient.Scope(world, player, NovalisLevel.LEVEL)));
        assertFalse(scope.matches(new NovalisMusicClient.Scope(new Object(), player, NovalisLevel.LEVEL)));
        assertFalse(scope.matches(new NovalisMusicClient.Scope(world, new Object(), NovalisLevel.LEVEL)));
        assertFalse(scope.matches(null));
    }

    @Test void triggerUsesInclusiveLocalFeetAndObservedExitOnly() {
        var box = new NovalisMusicBox(Vec3.ZERO, new Vec3(1, 0, 0), new Vec3(0, 1, 0),
                new Vec3(0, 0, 1), EXTERIOR, CAVE);
        var route = new NovalisMusicRoute(List.of(box));
        Vec3 outside = new Vec3(1.01, 0, 0);
        assertNull(route.sample(outside).request()); // Starting outside never requests a track.
        assertNull(route.sample(new Vec3(1, 1, 1)).request()); // All three faces inclusive.
        assertEquals(CAVE, route.sample(outside).request()); // The first outside sample chooses the side.
        assertNull(route.sample(new Vec3(1, 1, 1)).request());
        assertNull(route.sample(outside).request()); // Edge jitter cannot re-arm.
        assertNull(route.sample(outside).request());
        route.sample(Vec3.ZERO);
        Vec3 exitThroughTopAtXZero = new Vec3(0, 1.1, 0);
        assertEquals(EXTERIOR, route.sample(exitThroughTopAtXZero).request());
        route.sample(Vec3.ZERO);
        assertTrue(route.sample(new Vec3(10, 0, 0)).relocated());
        assertNull(route.sample(new Vec3(10, 0, 0)).request());
        route.sample(Vec3.ZERO);
        route.sample(Vec3.ZERO);
        route.reset(); // Reload/replacement cannot turn a previous arm into a new request.
        assertNull(route.sample(outside).request());
        assertNull(route.sample(outside).request());
    }

    @Test void waitsForTheArrivalPresentationAndBothVolumeSliders() {
        assertFalse(NovalisMusicClient.mayPlay(true, 1, 1));
        assertFalse(NovalisMusicClient.mayPlay(false, 0, 1));
        assertFalse(NovalisMusicClient.mayPlay(false, 1, 0));
        assertTrue(NovalisMusicClient.mayPlay(false, 0.1f, 0.1f));
    }

    @Test void streamingSoundResolvesWithoutAssetsStopsOnRevocationAndUsesMusicCategory() throws Exception {
        var admitted = new AtomicBoolean(true);
        var sound = new NovalisMusicSound(null, new NovalisMusicLoop(new byte[]{1, 0}, new byte[]{2, 0}),
                admitted::get);
        assertNotNull(sound.resolve(null));
        assertEquals(SoundSource.MUSIC, sound.getSource());
        assertTrue(sound.isRelative());
        assertEquals(SoundInstance.Attenuation.NONE, sound.getAttenuation());
        assertTrue(sound.getSound().shouldStream());
        assertFalse(sound.started());
        var stream = sound.getStream(null, sound.getSound(), false).join();
        assertEquals(44_100, stream.getFormat().getSampleRate());
        assertEquals(16, stream.getFormat().getSampleSizeInBits());
        assertEquals(1, stream.getFormat().getChannels());
        assertFalse(stream.getFormat().isBigEndian());
        assertTrue(stream.read(4).isDirect());
        admitted.set(false);
        assertTrue(sound.isStopped());
        assertNull(stream.read(4));
        assertTrue(sound.getStream(null, sound.getSound(), false).isCompletedExceptionally());
    }
}
