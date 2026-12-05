package com.github.giannigr.racmc.presentation.audio.level;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.presentation.client.audio.OriginalMusicHandoff;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.Musics;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.SelectMusicEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Headless visit retirement against the corrected shared client; no sound device is needed. */
class KerwanMusicLifecycleTest {
    @AfterEach
    void logout() {
        NovalisMusicClient.logout(null);
    }

    @Test
    void retiringEitherPlanetGivesDefaultSelectionBackAndRejectsLateOriginalCallbacks() throws Exception {
        Object player = new Object();
        var novalis = NovalisMusicClient.Scope.exterior(new Object(), player, NovalisLevel.LEVEL, true);
        var kerwan = NovalisMusicClient.Scope.exterior(new Object(), player, KerwanLevel.LEVEL, true);
        var outside = NovalisMusicClient.Scope.exterior(new Object(), player, Level.OVERWORLD, true);
        assertNull(outside);
        assertEquals("racmc:novalis_music", novalis.soundId().toString());
        assertEquals("racmc:kerwan_music", kerwan.soundId().toString());
        assertFalse(novalis.matches(kerwan));
        assertFalse(kerwan.matches(novalis));
        assertFalse(kerwan.matches(NovalisMusicClient.Scope.exterior(new Object(), player, KerwanLevel.LEVEL, true)));
        assertNull(NovalisMusicClient.Scope.exterior(kerwan.level(), player, KerwanLevel.LEVEL, false));

        assertRetiredOn(novalis, outside);
        assertRetiredOn(kerwan, outside);
        assertRetiredOn(novalis, kerwan);
        assertRetiredOn(kerwan, novalis);
    }

    @Test
    void aLateKerwanStreamCannotAttachAfterTheSharedEngineReloads() throws Exception {
        var generation = (AtomicLong) field(NovalisMusicClient.class, "ENGINE_GENERATION").get(null);
        long preparedAt = generation.get();
        var kerwan = NovalisMusicClient.Scope.exterior(new Object(), new Object(), KerwanLevel.LEVEL, true);
        try (var source = new NovalisMusicLoop(new byte[] {1, 0}, new byte[] {2, 0})) {
            var sound = new NovalisMusicSound(null, kerwan.soundId(), source, () -> generation.get() == preparedAt);
            assertFalse(sound.getStream(null, null, false).isCompletedExceptionally());
            NovalisMusicClient.SoundReload.load(null);
            assertTrue(sound.isStopped());
            assertTrue(sound.getStream(null, null, false).isCompletedExceptionally());
        }
    }

    @Test
    void aridiaAndRilgarUseDistinctLocalVisitsAndReleaseMusicOnDeparture() throws Exception {
        Object world = new Object(), player = new Object();
        var aridia = NovalisMusicClient.Scope.exterior(world, player, AridiaLevel.KEY, true);
        var rilgar = NovalisMusicClient.Scope.exterior(world, player, RilgarRaceCourse.LEVEL, true);
        assertEquals("racmc:aridia_music", aridia.soundId().toString());
        assertEquals("racmc:rilgar_music", rilgar.soundId().toString());
        assertNull(NovalisMusicClient.Scope.exterior(world, player, AridiaLevel.KEY, false));
        assertNull(NovalisMusicClient.Scope.exterior(world, player, RilgarRaceCourse.LEVEL, false));
        assertFalse(rilgar.matches(NovalisMusicClient.Scope.exterior(world, new Object(), rilgar.dimension(), true)));
        assertFalse(aridia.matches(NovalisMusicClient.Scope.exterior(new Object(), player, aridia.dimension(), true)));
        assertRetiredOn(aridia, null);
        assertRetiredOn(rilgar, null);
        assertRetiredOn(aridia, rilgar);
        assertRetiredOn(rilgar, aridia);
    }

    private static void assertRetiredOn(NovalisMusicClient.Scope oldScope, NovalisMusicClient.Scope next)
            throws Exception {
        var selection = new NovalisMusicClient.Selection(Path.of("fixture-not-read.iso"), 3);
        var score = new NovalisMusicScore(0, List.of(), Map.of(0, new byte[] {1, 0}, 1, new byte[] {2, 0}));
        var route = new NovalisMusicRoute(List.of());
        var voice = new FixtureVoice();
        var playback = new NovalisMusicPlayback(score, stream -> {
            voice.stream = stream;
            return voice;
        }, 0, true);
        playback.tick(0, route.sample(Vec3.ZERO));
        assertTrue(playback.reserved());

        var visitField = field(NovalisMusicClient.class, "visit");
        var visitType = visitField.getType();
        var constructor = visitType.getDeclaredConstructor(NovalisMusicClient.Scope.class);
        constructor.setAccessible(true);
        Object visit = constructor.newInstance(oldScope);
        field(visitType, "selection").set(visit, selection);
        field(visitType, "playback").set(visit, playback);
        field(visitType, "route").set(visit, route);
        visitField.set(null, visit);

        var select = new SelectMusicEvent(Musics.GAME, null);
        ((OriginalMusicHandoff) field(NovalisMusicClient.class, "HANDOFF").get(null))
                .select(null, select, playback.reserved());
        assertNull(select.getMusic());

        try (var late = score.main(0, false)) {
            var sound = new NovalisMusicSound(null, oldScope.soundId(), late, () -> !selection.retired);
            var reconcile = NovalisMusicClient.class.getDeclaredMethod("reconcilePlayback", Minecraft.class,
                    Rac1MediaManager.class, NovalisMusicClient.Scope.class);
            reconcile.setAccessible(true);
            reconcile.invoke(null, null, null, next);
            assertNull(visitField.get(null));
            assertTrue(selection.retired);
            assertFalse(playback.reserved());
            assertTrue(voice.stopped);
            assertTrue(sound.getStream(null, null, false).isCompletedExceptionally());
        }
        var restored = new SelectMusicEvent(Musics.GAME, null);
        NovalisMusicClient.selectMusic(restored);
        assertSame(Musics.GAME, restored.getMusic());
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static final class FixtureVoice implements NovalisMusicPlayback.Voice {
        private net.minecraft.client.sounds.AudioStream stream;
        private boolean stopped;

        @Override public boolean active() { return !stopped; }
        @Override public boolean started() { return !stopped; }
        @Override public void gain(float gain) {}
        @Override public void stop() {
            stopped = true;
            try {
                stream.close();
            } catch (java.io.IOException failure) {
                throw new AssertionError(failure);
            }
        }
    }
}
