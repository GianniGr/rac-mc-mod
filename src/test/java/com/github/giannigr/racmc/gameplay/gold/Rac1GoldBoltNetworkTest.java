package com.github.giannigr.racmc.gameplay.gold;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork.CountSnapshot;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork.PickupFeedback;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork.SpendableSnapshot;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork.StageEnded;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork.StagedPickup;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldBoltSites;
import io.netty.buffer.Unpooled;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.OptionalLong;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.Test;

class Rac1GoldBoltNetworkTest {
    private static final ResourceLocation OVERWORLD = ResourceLocation.withDefaultNamespace("overworld");
    private static final ResourceLocation NETHER = ResourceLocation.withDefaultNamespace("the_nether");

    @Test
    void runtimeRegistersOnlyClientboundPlayPayloads() throws Exception {
        var root = Path.of(System.getProperty("racmc.projectDir"));
        var network = Files.readString(root.resolve(
                "src/main/java/com/github/giannigr/racmc/gameplay/gold/Rac1GoldBoltNetwork.java"));
        assertEquals(4, network.split("\\.playToClient\\(", -1).length - 1);
        assertTrue(network.contains("registrar(\"gold-bolt-spendable-1\").optional()"));
        assertFalse(network.contains(".playToServer("));
        assertFalse(network.contains(".playBidirectional("));
        assertFalse(network.contains("gold_bolt_ownership"));
        assertFalse(network.contains("import net.minecraft.client"));
    }

    @Test
    void v2CodecsCarryQuietLongTotalImmediateFeedbackAndImmutableDetachedStage() {
        assertEquals("2", Rac1GoldBoltNetwork.VERSION);
        assertEquals(0, roundtrip(CountSnapshot.CODEC, new CountSnapshot(0, OVERWORLD)).revision());
        long count = 8_000_000_000L;
        var immediate = roundtrip(PickupFeedback.CODEC, new PickupFeedback(count, OVERWORLD, null));
        assertEquals(count, immediate.revision());
        assertNull(immediate.stage());

        var pos = new BlockPos.MutableBlockPos(-12, 72, 33);
        var incarnation = UUID.fromString("6d903834-de0e-4e16-9042-6ea958cd9461");
        var stage = new StagedPickup(81, OVERWORLD, pos, incarnation, 398, 133,
                new Vec3(-11.5, 72, 32.8), 135);
        pos.set(0, 0, 0);
        assertEquals(new BlockPos(-12, 72, 33), stage.pos());
        assertEquals(531, stage.endTick());
        assertEquals(81 ^ incarnation.getMostSignificantBits()
                ^ Long.rotateLeft(incarnation.getLeastSignificantBits(), 32), stage.cueSeed());
        var staged = new PickupFeedback(count + 1, OVERWORLD, stage);
        assertEquals(staged, roundtrip(PickupFeedback.CODEC, staged));
        var ended = new StageEnded(stage.token(), stage.dimension());
        assertEquals(ended, roundtrip(StageEnded.CODEC, ended));
    }

    @Test
    void rejectsMisScopedAndInvalidWireFields() {
        assertThrows(IllegalArgumentException.class, () -> new CountSnapshot(-1, OVERWORLD));
        assertThrows(IllegalArgumentException.class, () -> new SpendableSnapshot(-1, OVERWORLD));
        assertThrows(IllegalArgumentException.class, () -> new PickupFeedback(0, OVERWORLD, null));
        UUID id = UUID.randomUUID();
        assertThrows(IllegalArgumentException.class, () -> new StagedPickup(
                1, OVERWORLD, BlockPos.ZERO, id, 0, 134, Vec3.ZERO, 0));
        assertThrows(IllegalArgumentException.class, () -> new StagedPickup(
                1, OVERWORLD, BlockPos.ZERO, id, 0, 133, new Vec3(0, Double.NaN, 0), 0));
        assertThrows(IllegalArgumentException.class, () -> new StagedPickup(
                1, OVERWORLD, BlockPos.ZERO, id, 0, 133, Vec3.ZERO, Float.POSITIVE_INFINITY));
        var stage = new StagedPickup(1, OVERWORLD, BlockPos.ZERO, id, 0, 133, Vec3.ZERO, 0);
        assertThrows(IllegalArgumentException.class, () -> new PickupFeedback(1, NETHER, stage));
        assertThrows(IllegalArgumentException.class, () -> new StageEnded(0, OVERWORLD));
    }

    @Test
    void cavePickupOwnerAndLateObserverResolveTheSameAuthoredPlacement() {
        var site = NovalisGoldBoltSites.SITES.getFirst();
        var feet = site.pickupPoint().add(0, -.32, 1);
        var pickup = new StagedPickup(81, site.dimension(), site.sceneCell(), site.receipt(), 398,
                Rac1GoldBoltNetwork.STAGE_TICKS, feet, 135);
        var owner = roundtrip(PickupFeedback.CODEC, new PickupFeedback(1, site.dimension(), pickup)).stage();
        var key = new Rac1GoldBoltObserverNetwork.Key(site.dimension(), 35, UUID.randomUUID(), site.receipt(), 398);
        var observer = roundtrip(Rac1GoldBoltObserverNetwork.Start.CODEC,
                new Rac1GoldBoltObserverNetwork.Start(key, site.sceneCell(), feet, 135, 403));

        assertSame(site, Rac1AuthoredGoldBoltSites.matchingSite(owner.dimension(), owner.pos(), owner.incarnation()));
        assertSame(site, Rac1AuthoredGoldBoltSites.matchingSite(
                observer.key().dimension(), observer.site(), observer.key().incarnation()));
        assertEquals(owner.startTick(), observer.key().startTick());
        assertEquals(owner.feet(), observer.feet());
    }

    @Test
    void observerWireCarriesOnlyPublicSceneInputsAndExactEndKey() throws Exception {
        var root = Path.of(System.getProperty("racmc.projectDir"));
        var network = Files.readString(root.resolve(
                "src/main/java/com/github/giannigr/racmc/gameplay/gold/Rac1GoldBoltObserverNetwork.java"));
        assertEquals(2, network.split("\\.playToClient\\(", -1).length - 1);
        assertFalse(network.contains(".playToServer("));
        assertFalse(network.contains(".playBidirectional("));
        assertTrue(network.contains(".optional()"));
        assertFalse(Rac1GoldBoltObserverNetwork.ObserverPacket.class.isAssignableFrom(PickupFeedback.class));
        assertFalse(Rac1GoldBoltObserverNetwork.ObserverPacket.class.isAssignableFrom(CountSnapshot.class));
        assertFalse(Rac1GoldBoltObserverNetwork.ObserverPacket.class.isAssignableFrom(SpendableSnapshot.class));
        assertFalse(Rac1GoldBoltObserverNetwork.ObserverPacket.class.isAssignableFrom(StageEnded.class));

        var key = new Rac1GoldBoltObserverNetwork.Key(OVERWORLD, 35, UUID.randomUUID(), UUID.randomUUID(), 100);
        var site = new BlockPos.MutableBlockPos(1, 64, -2);
        var feet = new Vec3(1.5, 64, -2.6);
        var start = new Rac1GoldBoltObserverNetwork.Start(key, site, feet, 27, 154);
        site.set(0, 0, 0);
        assertEquals(new BlockPos(1, 64, -2), start.site());
        assertEquals(start, roundtrip(Rac1GoldBoltObserverNetwork.Start.CODEC, start));
        var end = new Rac1GoldBoltObserverNetwork.End(key);
        assertEquals(end, roundtrip(Rac1GoldBoltObserverNetwork.End.CODEC, end));
        assertThrows(IllegalArgumentException.class,
                () -> new Rac1GoldBoltObserverNetwork.Start(key, site, feet, 27, 99));
        assertThrows(IllegalArgumentException.class,
                () -> new Rac1GoldBoltObserverNetwork.Start(key, site, feet, 27, key.endTick()));
        assertThrows(IllegalArgumentException.class,
                () -> new Rac1GoldBoltObserverNetwork.Start(key, site, feet, Float.NaN, 154));
    }

    @Test
    void countCannotReplayOrLeakAcrossWorldPlayerAndReconnectContext() {
        var recipient = new GoldBoltClientSync.Recipient();
        var firstPlayer = new Object();
        var secondPlayer = new Object();
        var firstWorld = new Object();
        recipient.context(firstPlayer, firstWorld, OVERWORLD);
        assertTrue(recipient.count().isEmpty());
        recipient.snapshot(secondPlayer, new CountSnapshot(7, OVERWORLD));
        recipient.snapshot(firstPlayer, new CountSnapshot(8, NETHER));
        assertTrue(recipient.count().isEmpty());
        recipient.snapshot(firstPlayer, new CountSnapshot(0, OVERWORLD));
        assertEquals(OptionalLong.of(0), recipient.count());
        var pickup = new PickupFeedback(1, OVERWORLD, null);
        assertTrue(recipient.pickup(firstPlayer, pickup));
        assertFalse(recipient.pickup(firstPlayer, pickup));
        recipient.snapshot(firstPlayer, new CountSnapshot(0, OVERWORLD));
        assertEquals(OptionalLong.of(1), recipient.count());

        recipient.context(firstPlayer, new Object(), NETHER);
        assertFalse(recipient.pickup(firstPlayer, pickup));
        assertFalse(recipient.matches(firstPlayer, OVERWORLD));
        assertTrue(recipient.count().isEmpty());
        recipient.snapshot(firstPlayer, new CountSnapshot(1, NETHER));
        assertEquals(OptionalLong.of(1), recipient.count());

        recipient.context(null, null, null);
        assertTrue(recipient.count().isEmpty());
        recipient.context(secondPlayer, new Object(), OVERWORLD);
        assertFalse(recipient.pickup(firstPlayer, pickup));
        recipient.snapshot(secondPlayer, new CountSnapshot(12, OVERWORLD));
        assertEquals(OptionalLong.of(12), recipient.count());
    }

    @Test
    void walletShowsSpendableChangesWithoutAdvancingPickupRevision() {
        var recipient = new GoldBoltClientSync.Recipient();
        var player = new Object();
        recipient.context(player, new Object(), OVERWORLD);
        recipient.snapshot(player, new CountSnapshot(1, OVERWORLD));
        assertEquals(OptionalLong.of(1), recipient.walletCount(), "Legacy server fallback");

        var credited = new SpendableSnapshot(5, OVERWORLD);
        assertEquals(credited, roundtrip(SpendableSnapshot.CODEC, credited));
        recipient.spendable(new Object(), credited);
        recipient.spendable(player, new SpendableSnapshot(5, NETHER));
        assertEquals(OptionalLong.of(1), recipient.walletCount());
        recipient.spendable(player, credited);
        assertEquals(OptionalLong.of(5), recipient.walletCount());
        assertEquals(OptionalLong.of(1), recipient.count());

        assertTrue(recipient.pickup(player, new PickupFeedback(2, OVERWORLD, null)));
        recipient.spendable(player, new SpendableSnapshot(0, OVERWORLD));
        assertEquals(OptionalLong.of(0), recipient.walletCount());
        assertEquals(OptionalLong.of(2), recipient.count());
        recipient.context(player, new Object(), OVERWORLD);
        assertTrue(recipient.walletCount().isEmpty(), "A replacement world must not inherit the previous balance");
    }

    private static <T> T roundtrip(StreamCodec<RegistryFriendlyByteBuf, T> codec, T value) {
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.OTHER);
        try {
            codec.encode(buffer, value);
            T decoded = codec.decode(buffer);
            assertFalse(buffer.isReadable());
            return decoded;
        } finally {
            buffer.release();
        }
    }
}
