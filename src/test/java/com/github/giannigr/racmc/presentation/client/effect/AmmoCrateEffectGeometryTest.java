package com.github.giannigr.racmc.presentation.client.effect;

import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectBankTest;
import com.github.giannigr.racmc.games.rac1.asset.effect.Rac1BlastTables;
import com.github.giannigr.racmc.gameplay.effect.EffectClock;
import com.github.giannigr.racmc.gameplay.effect.EffectPlaybackSession;
import com.github.giannigr.racmc.gameplay.effect.EffectRuntime.Geometry;
import com.github.giannigr.racmc.gameplay.effect.EffectSignal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static com.github.giannigr.racmc.gameplay.effect.EffectSignal.*;
import static org.junit.jupiter.api.Assertions.*;

class AmmoCrateEffectGeometryTest {
    private static final String DIMENSION = "minecraft:overworld";
    private static final Point ANCHOR = new Point(1.5, 65, 2.5);

    @Test void runtimeRotationKeepsSourceEulerOrderAcrossImportedCoordinateBasis() {
        var angles = new Point(.34, 1.17, -2.13);
        var sourceVertex = new Vector3f(-.32f, .18f, .27f);
        var sourceWorld = new Matrix3f()
                .rotationZ((float) angles.z()).rotateY((float) angles.y()).rotateX((float) angles.x())
                .transform(new Vector3f(sourceVertex));
        var expected = new Vector3f(sourceWorld.x, sourceWorld.z, -sourceWorld.y);
        var imported = new Vector3f(sourceVertex.x, sourceVertex.z, -sourceVertex.y);
        var actual = EffectWorldRenderer.meshRotation(Geometry.SOURCE_EULER_MESH, angles).transform(imported);
        assertEquals(expected.x, actual.x, 1e-6);
        assertEquals(expected.y, actual.y, 1e-6);
        assertEquals(expected.z, actual.z, 1e-6);
    }

    @Test void confirmationBeforeReadyUsesOnlyFallbackAndCannotReplayWhenMediaAttaches() {
        var world = new Object();
        var queue = queue(world);
        var fallback = new ArrayList<EffectSignal>();
        var signal = signal(100);
        assertTrue(queue.enqueue(world, signal, 100));
        queue.present(world, 101, false, ignored -> fail("No original kit"), fallback::add);
        assertEquals(List.of(signal), fallback);
        assertFalse(queue.enqueue(world, signal, 102));
        queue.present(world, 102, true, ignored -> fail("Fallback already consumed it"), fallback::add);
        assertEquals(List.of(signal), fallback);
    }

    @Test void reloadBetweenEnqueueAndFirstDrawFallsBackOnceAcrossRepeatedInvalidation() {
        var world = new Object();
        var queue = queue(world);
        var session = readySession();
        var signal = signal(100);
        var fallback = new ArrayList<EffectSignal>();
        assertTrue(queue.enqueue(world, signal, 100));
        assertEquals(0, session.runtime().size());
        session.clear();
        session.clear(); // Multiple media invalidations still leave the world confirmation pending.
        queue.present(world, 105, false, ignored -> fail("Kit was invalidated"), fallback::add);
        assertEquals(List.of(signal), fallback);
        queue.present(world, 105, false, ignored -> fail("Unexpected original replay"), fallback::add);
        assertFalse(queue.enqueue(world, signal, 105));
        queue.present(world, 105, true, ignored -> fail("Unexpected original replay"), fallback::add);
        assertEquals(List.of(signal), fallback);
    }

    @Test void rebuiltSessionCanDrawThePendingBurstButNeverMigratesADrawnBurst() {
        var world = new Object();
        var queue = queue(world);
        var originalSession = readySession();
        var signal = signal(100);
        assertTrue(queue.enqueue(world, signal, 100));
        originalSession.clear();
        var rebuiltSession = readySession();
        rebuiltSession.advance(4.5, false, 90, List.of());
        assertTrue(rebuiltSession.advance(5.05, false, 101, List.of()).discontinuity());
        queue.present(world, 101, true, accepted -> assertTrue(rebuiltSession.receive(accepted, 101, ANCHOR)),
                ignored -> fail("Original kit has reattached"));
        assertEquals(14, rebuiltSession.runtime().size());
        rebuiltSession.clear();
        queue.present(world, 102, false, ignored -> fail("Original replay"), ignored -> fail("Fallback replay"));
        assertFalse(queue.enqueue(world, signal, 102));
        assertEquals(0, rebuiltSession.runtime().size());
    }

    @Test void differentLevelIdentityIsRejectedEvenBeforeTickSyncAndWithTheSameDimension() {
        var oldWorld = new Object();
        var newWorld = new Object();
        var queue = queue(oldWorld);
        assertTrue(queue.enqueue(oldWorld, signal(100), 100));
        assertFalse(queue.isCurrentWorld(newWorld));
        assertFalse(queue.enqueue(newWorld, signal(100), 100));
        queue.present(newWorld, 100, true, ignored -> fail("Old level rendered during transition"),
                ignored -> fail("Old level fallback during transition"));
        queue.beginWorld(newWorld, DIMENSION);
        queue.present(newWorld, 101, false, ignored -> fail("Old level migrated"),
                ignored -> fail("Old level migrated"));
        var newSignal = signal(101);
        assertTrue(queue.enqueue(newWorld, newSignal, 101));
        queue.present(newWorld, 101, true, accepted -> assertEquals(newSignal, accepted),
                ignored -> fail("New world kit is ready"));
    }

    @Test void noUsableFallbackConsumesTheConfirmationAndStaleOrOverflowEventsDoNotReplay() {
        var world = new Object();
        var queue = queue(world);
        var noMaterial = new ArrayList<EffectSignal>();
        var missing = signal(100);
        var stale = signal(99);
        assertTrue(queue.enqueue(world, stale, 100));
        assertTrue(queue.enqueue(world, missing, 100));
        // A missing binding submits no terrain particles; the chosen route still owns the event.
        queue.present(world, 105, false, ignored -> fail("Kit absent"), noMaterial::add);
        assertEquals(List.of(missing), noMaterial);
        assertFalse(queue.enqueue(world, missing, 105));
        assertFalse(queue.enqueue(world, signal(99), 105));
        queue.present(world, 105, true, ignored -> fail("No late original"), ignored -> fail("No late fallback"));

        for (int i = 0; i < 128; i++) assertTrue(queue.enqueue(world, signal(106), 106));
        var overflow = signal(106);
        assertFalse(queue.enqueue(world, overflow, 106));
        queue.present(world, 106, false, ignored -> fail("Kit absent"), noMaterial::add);
        assertEquals(129, noMaterial.size());
        assertFalse(queue.enqueue(world, overflow, 106), "Capacity rejection must not bypass dedup");
    }

    private static Rac1EffectClient.PendingAmmoBreaks queue(Object world) {
        var queue = new Rac1EffectClient.PendingAmmoBreaks();
        queue.beginWorld(world, DIMENSION);
        return queue;
    }

    private static EffectSignal signal(long tick) {
        return new EffectSignal(Semantic.CRATE_BREAK_AMMO, DIMENSION, UUID.randomUUID(), 0, tick,
                17, Op.START, ANCHOR);
    }

    private static EffectPlaybackSession readySession() {
        var session = new EffectPlaybackSession(EffectBankTest.SHA1, EffectClock.Profile.NTSC, 2048);
        session.beginWorld(DIMENSION, 1);
        session.blastTables(new Rac1BlastTables(new float[12], new float[12], new int[6], new int[6]));
        session.ammoBreakDust(new EffectAssetRef(EffectBankTest.SHA1, 1, EffectAssetRef.Bank.PARTICLE, 7));
        return session;
    }
}
