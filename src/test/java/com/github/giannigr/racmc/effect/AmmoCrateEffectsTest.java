package com.github.giannigr.racmc.effect;

import com.github.giannigr.racmc.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.asset.effect.EffectBankTest;
import com.github.giannigr.racmc.asset.effect.ParticleFrameLists;
import com.github.giannigr.racmc.asset.effect.Rac1BlastTables;
import io.netty.buffer.Unpooled;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;
import static com.github.giannigr.racmc.effect.EffectSignal.*;
import static org.junit.jupiter.api.Assertions.*;

class AmmoCrateEffectsTest {
    private static final Point ANCHOR = new Point(10.5, 64.25, 20.5);
    private static final Point CAMERA = ANCHOR.add(4, 2, 0);
    private static final String SHA1 = EffectBankTest.SHA1;
    private static final EffectAssetRef DUST = new EffectAssetRef(SHA1, 1, EffectAssetRef.Bank.PARTICLE, 7);
    private static final String OVERWORLD = "minecraft:overworld";

    @Test void recipientNegotiationChoosesOneWireShapeAndLegacyWireKeepsItsName() throws Exception {
        var signal = signal(100);
        assertInstanceOf(Rac1EffectNetwork.AmmoBreakPacket.class,
                Rac1EffectNetwork.ammoBreakPacket(signal, true, true));
        var modern = assertInstanceOf(Rac1EffectNetwork.AmmoBreakPacket.class,
                Rac1EffectNetwork.ammoBreakPacket(signal, true, false));
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            Rac1EffectNetwork.AmmoBreakPacket.CODEC.encode(buffer, modern);
            assertTrue(buffer.readableBytes() <= EffectSignalCodec.MAX_BYTES + 2);
            assertEquals(modern, Rac1EffectNetwork.AmmoBreakPacket.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
        var legacy = assertInstanceOf(Rac1EffectNetwork.Packet.class,
                Rac1EffectNetwork.ammoBreakPacket(signal, false, true));
        var decoded = EffectSignalCodec.read(EffectSignalCodec.write(legacy.signal()));
        assertEquals(new EffectSignal(Semantic.CRATE_BREAK_WOOD, OVERWORLD, signal.lifecycle(), 0,
                signal.serverTick(), signal.seed(), Op.START, signal.anchor()), decoded);
        assertNull(Rac1EffectNetwork.ammoBreakPacket(signal, false, false));
        assertThrows(IllegalArgumentException.class, () -> new Rac1EffectNetwork.AmmoBreakPacket(decoded));
    }

    @Test void sixDustPuffsAndTwoImportedShardSizesDrawTogetherAfterAClockStall() {
        var session = ready(2048);
        advance(session, 100);
        var signal = signal(110);
        assertTrue(session.receive(signal, 110, CAMERA));
        assertFalse(session.receive(signal, 110, CAMERA));
        assertTrue(advance(session, 110).discontinuity());
        var initial = session.runtime().snapshot(CAMERA, 1);
        assertEquals(14, initial.size());
        var large = initial.stream().filter(d -> d.asset().sourceId() == 357).toList();
        var small = initial.stream().filter(d -> d.asset().sourceId() == 358).toList();
        var dust = initial.stream().filter(d -> d.asset().equals(DUST)).toList();
        assertEquals(4, large.size());
        assertEquals(4, small.size());
        assertEquals(6, dust.size());
        assertTrue(large.stream().allMatch(d -> d.geometry() == EffectRuntime.Geometry.SOURCE_EULER_MESH
                && d.size() == 1 && d.material() == EffectMaterial.NORMAL_REPEAT));
        assertTrue(small.stream().allMatch(d -> d.size() >= .25 && d.size() <= .5));
        assertTrue(dust.stream().allMatch(d -> d.size() == 50000 && d.material() == EffectMaterial.ADDITIVE
                && d.position().y() >= ANCHOR.y() && d.position().y() <= ANCHOR.y() + .6
                && (d.rgba() & 255) > 0));
        // Camera +X maps to source angle zero before quarter-turn quantization.
        // First table point is (.25, 0, .8): after the ~180° turn it appears on the -X side.
        var first = large.stream().min(java.util.Comparator.comparingLong(EffectRuntime.Draw::handle)).orElseThrow();
        assertEquals(ANCHOR.x() + .25 * Math.cos(3.14), first.position().x(), 1e-6);
        assertEquals(ANCHOR.z() - .25 * Math.sin(3.14), first.position().z(), 1e-6);
        assertEquals(3.14 + .3, first.rotation().z(), 1e-6);
        assertEquals(initial, session.runtime().snapshot(CAMERA, 1));

        advance(session, 111);
        var moved = session.runtime().snapshot(CAMERA, 1).stream()
                .filter(d -> d.handle() == first.handle()).findFirst().orElseThrow();
        assertTrue(moved.position().y() > first.position().y());
        assertTrue(moved.position().x() < first.position().x());
        assertNotEquals(first.rotation(), moved.rotation());
        for (int tick = 112; tick < 185; tick++) advance(session, tick);
        assertEquals(0, session.runtime().size());
    }

    @Test void missingTablesOrDustAndOldWorldPacketsCannotStartABurst() {
        var session = new EffectPlaybackSession(SHA1, EffectClock.Profile.PAL, 2048);
        session.beginWorld(OVERWORLD, 1);
        session.ammoBreakDust(DUST);
        assertFalse(session.ammoBreakReady());
        assertFalse(session.receive(signal(100), 100, CAMERA));
        session.ammoBreakDust(null);
        session.blastTables(tables());
        assertFalse(session.ammoBreakReady());
        assertFalse(session.receive(signal(101), 101, CAMERA));
        session.ammoBreakDust(DUST);
        assertTrue(session.ammoBreakReady());
        assertTrue(session.receive(signal(102), 102, CAMERA));
        session.beginWorld("minecraft:the_nether", 2);
        assertFalse(session.receive(signal(102), 102, CAMERA));
        advance(session, 102);
        assertEquals(0, session.runtime().size());
        session.beginWorld(OVERWORLD, 3);
        assertTrue(session.receive(signal(103), 103, CAMERA));
        advance(session, 109);
        assertEquals(0, session.runtime().size(), "Never replay an aged queued event");
    }

    @Test void limitedPoolStillEmitsBoundedDustAndShardsWithoutFlash() {
        var session = ready(10);
        assertTrue(session.receive(signal(100), 100, CAMERA));
        advance(session, 100);
        var draws = session.runtime().snapshot(CAMERA, 1);
        assertEquals(7, draws.size());
        assertEquals(6, draws.stream().filter(d -> d.asset().equals(DUST)).count());
        assertEquals(1, draws.stream().filter(d -> d.asset().sourceId() == 357).count());
    }

    @Test void dustUsesType13StoredTextureEvenWhenTheListStartsAtOffsetZero() throws Exception {
        var bytes = ByteBuffer.allocate(16 + 14 * 4 + 1).order(ByteOrder.LITTLE_ENDIAN);
        bytes.putInt(14).putInt(8).putInt(16 + 14 * 4).putInt(1);
        bytes.put(bytes.capacity() - 1, (byte) 7);
        assertEquals(DUST, Rac1BlastVisuals.crateDustTexture(SHA1, new ParticleFrameLists(bytes.array())));
    }

    private static EffectSignal signal(long tick) {
        return new EffectSignal(Semantic.CRATE_BREAK_AMMO, OVERWORLD, UUID.randomUUID(), 0, tick,
                17, Op.START, ANCHOR);
    }

    private static EffectPlaybackSession ready(int capacity) {
        var session = new EffectPlaybackSession(SHA1, EffectClock.Profile.NTSC, capacity);
        session.beginWorld(OVERWORLD, 1);
        session.blastTables(tables());
        session.ammoBreakDust(DUST);
        return session;
    }

    private static EffectClock.Advance advance(EffectPlaybackSession session, long tick) {
        session.collisionContext(CAMERA, Rac1ProceduralEffects.NO_COLLISION);
        return session.advance(tick / 20.0, false, tick, List.of());
    }

    private static Rac1BlastTables tables() {
        return new Rac1BlastTables(new float[]{.25f, 0, .8f, -.3f, .2f, .7f, -.2f, -.3f, .6f, .2f, -.3f, .75f},
                new float[]{.1f, .2f, .3f, 1, 2, 3, 0, 0, 0, 1, 1, 1}, new int[6], new int[6]);
    }
}
