package com.github.giannigr.racmc.gameplay.loot;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.weapons.BlasterAmmo;
import com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import net.neoforged.neoforge.network.registration.NetworkChannel;
import net.neoforged.neoforge.network.registration.NetworkPayloadSetup;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@GameTestHolder("racmc_ranged")
@PrefixGameTestTemplate(false)
public final class CrateAmmoPresentationGameTests {
    private static final List<Rac1AmmoPolicy> ORIGINAL_PICKUPS =
            List.of(Rac1AmmoPolicy.BLASTER, Rac1AmmoPolicy.BOMB_GLOVE);

    private CrateAmmoPresentationGameTests() {}

    @GameTest(template = "empty", batch = "ranged_ammo_motion")
    public static void genuineGroundedCrateKeepsNativeArcAndFirstSupportThroughSaveLoad(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(4, 3, 4));
        var at = Vec3.atBottomCenterOf(pos);
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        var state = RacMcBlocks.crate(Rac1Crates.AMMO).get().defaultBlockState();
        level.setBlockAndUpdate(pos, state);
        Rac1CrateRewards.destroy(level, pos, state, null);
        var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2), e -> BlasterAmmo.matches(e.getItem()));
        h.assertTrue(drops.size() == 1, "Expected exactly one native reward entity");
        var drop = drops.getFirst();
        h.assertTrue(drop.getType() == EntityType.ITEM && drop.position().equals(at) && drop.getTarget() == null
                && drop.hasPickUpDelay() && Rac1CrateAmmoDrop.isMarked(drop), "Dropped entity changed type, source, or admission");
        int units = drop.getItem().getCount();
        h.assertTrue(units == 25 || units == 50, "Payout changed");
        var floorFrom = pos.offset(-4, -1, -4);
        var floorTo = pos.offset(4, -1, 4);
        for (var floor : BlockPos.betweenClosed(floorFrom, floorTo)) {
            level.setBlockAndUpdate(floor, Blocks.STONE_SLAB.defaultBlockState());
        }

        var velocity = drop.getDeltaMovement();
        double gravity = Rac1CrateAmmoDrop.GRAVITY_PER_TICK;
        drop.tick();
        h.assertTrue(drop.position().distanceToSqr(at.add(velocity).add(0, -gravity / 2, 0)) < 1e-10,
                "The first native move did not use the authored launch");

        var saved = drop.saveWithoutId(new CompoundTag());
        var restored = EntityType.ITEM.create(level);
        restored.load(saved);
        h.assertTrue(restored.getItem().getCount() == units && restored.hasPickUpDelay()
                && restored.position().equals(drop.position()) && restored.getDeltaMovement().equals(drop.getDeltaMovement())
                && Rac1CrateAmmoDrop.isMarked(restored), "Midair reload lost native stack or flight");
        drop.discard();
        for (int tick = 0; tick < 40 && !restored.onGround(); tick++) restored.tick();
        var landed = restored.position();
        h.assertTrue(restored.onGround() && Math.abs(landed.y - (pos.getY() - 0.5)) < 1e-6
                && restored.getDeltaMovement().equals(Vec3.ZERO),
                "First slab contact did not stop movement: " + landed + " / " + restored.getDeltaMovement());
        for (int tick = 0; tick < 10; tick++) restored.tick();
        h.assertTrue(restored.position().equals(landed) && restored.getDeltaMovement().equals(Vec3.ZERO),
                "Grounded ammo crept or bounced");

        var rested = EntityType.ITEM.create(level);
        rested.load(restored.saveWithoutId(new CompoundTag()));
        rested.tick();
        h.assertTrue(rested.position().equals(landed) && rested.getDeltaMovement().equals(Vec3.ZERO)
                && Rac1CrateAmmoDrop.isMarked(rested), "Resting save moved on reload");
        for (var floor : BlockPos.betweenClosed(floorFrom, floorTo)) {
            level.removeBlock(floor, false);
        }
        rested.tick();
        h.assertTrue(rested.getY() < landed.y && !rested.onGround(), "Removing support did not resume physics");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "ranged_ammo_take")
    public static void observersGetOnlyRealTakesAndLegacyReceivesTheNativePacket(GameTestHelper h) {
        var level = h.getLevel();
        var at = Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(4, 4, 4)));
        var collector = viewer(level, at.add(.1, 0, 0), true);
        var observer = viewer(level, at.add(2, 0, 0), true);
        var legacy = viewer(level, at.add(-2, 0, 0), false);
        for (var viewer : List.of(collector, observer, legacy)) {
            allowFixtureChunk(viewer, at);
        }
        try {
            for (var stock : ORIGINAL_PICKUPS) {
                var ammo = stock.ammo().orElseThrow();
                var item = Rac1CrateAmmoDrop.create(level, at, new ItemStack(ammo, stock.pickupUnits()), UUID.randomUUID());
                item.setDefaultPickUpDelay();
                h.assertTrue(level.addFreshEntity(item), "Item failed admission");
                h.assertTrue(Rac1CrateAmmoDrop.isMarked(item), stock.name() + " lost its original pickup presentation");
                h.assertTrue(level.getChunkSource().chunkMap.getPlayersWatching(item)
                        .containsAll(List.of(collector.player, observer.player, legacy.player)), "Fixture players must track the actual item");
                h.assertTrue(observer.hasOriginAfterSpawn(item.getId()), "Origin must follow add entity in the tracking bundle");
                h.assertTrue(!legacy.hasOriginAfterSpawn(item.getId()), "Legacy watcher got an optional crate marker");

                var inventory = collector.player.getInventory();
                for (int i = 0; i < inventory.items.size(); i++) inventory.items.set(i, new ItemStack(Items.STONE, 64));
                inventory.items.set(0, new ItemStack(ammo, 63));
                item.playerTouch(collector.player);
                h.assertTrue(observer.takes().isEmpty() && stock.count(inventory) == 63, "Default delay was bypassed");
                item.setNoPickUpDelay();
                item.setTarget(observer.player.getUUID());
                item.playerTouch(collector.player);
                h.assertTrue(observer.takes().isEmpty() && stock.count(inventory) == 63, "Native target was bypassed");
                item.setTarget(null);
                Consumer<ItemEntityPickupEvent.Pre> veto = event -> {
                    if (event.getItemEntity() == item) event.setCanPickup(TriState.FALSE);
                };
                NeoForge.EVENT_BUS.addListener(veto);
                try {
                    item.playerTouch(collector.player);
                    h.assertTrue(observer.takes().isEmpty() && stock.count(inventory) == 63, "Veto was bypassed");
                } finally {
                    NeoForge.EVENT_BUS.unregister(veto);
                }

                item.getEntityData().packDirty(); // Exclude the initial stack from the partial-update assertion.
                item.playerTouch(collector.player);
                var take = observer.takes().getFirst();
                h.assertTrue(!item.isRemoved() && item.getItem().getCount() == stock.pickupUnits() - 1
                        && stock.count(inventory) == 64 && item.getEntityData().isDirty(), "Rest of partial stack was not retained and synced");
                h.assertTrue(observer.takes().size() == 1 && collector.takes().equals(List.of(take))
                        && take.art() == Rac1AmmoPresentationNetwork.Art.of(new ItemStack(ammo))
                        && take.origin().equals(at) && take.collectorUuid().equals(collector.player.getUUID())
                        && take.endpoint().y == collector.player.getY(.5), "Accepted take did not reach collector and observer once");
                h.assertTrue(legacy.takes().isEmpty() && legacy.nativeTakes() == 0 && observer.nativeTakes() == 0,
                        "A partial insertion should use stack metadata; native add returns false");

                item.playerTouch(collector.player);
                h.assertTrue(observer.takes().size() == 1 && !item.isRemoved(), "Full survival inventory played a take");
                inventory.items.set(1, ItemStack.EMPTY);
                item.playerTouch(collector.player);
                h.assertTrue(observer.takes().size() == 2 && item.isRemoved()
                        && stock.count(inventory) == 63 + stock.pickupUnits(), "Remainder did not pay/animate exactly once");
                h.assertTrue(legacy.takes().isEmpty() && legacy.nativeTakes() == 1 && observer.nativeTakes() == 0,
                        "Optional flight duplicated vanilla rendering or suppressed legacy playback");

                inventory.items.set(1, new ItemStack(ammo, 64));
                collector.player.setGameMode(GameType.CREATIVE);
                var creative = Rac1CrateAmmoDrop.create(level, at, new ItemStack(ammo), UUID.randomUUID());
                level.addFreshEntity(creative);
                creative.playerTouch(collector.player);
                h.assertTrue(creative.isRemoved() && observer.takes().size() == 2
                        && collector.takes().size() == 2, "Creative zero-gain disposal played a take");
                collector.player.setGameMode(GameType.SURVIVAL);
                for (var viewer : List.of(collector, observer, legacy)) viewer.packets.clear();
            }
        } finally {
            for (var viewer : List.of(collector, observer, legacy)) {
                level.removePlayerImmediately(viewer.player, Entity.RemovalReason.DISCARDED);
                viewer.channel.finishAndReleaseAll();
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "ranged_ammo_native_fallback")
    public static void additionalOrdinaryCrateStockKeepsOneNativeDropAndFullTake(GameTestHelper h) {
        // #66 has only the original pair. New ordinary crates can route additional stock, but
        // ammo-less weapons and the separately awarded R.Y.N.O. ammo are outside this fixture.
        var additionalStock = Arrays.stream(Rac1AmmoPolicy.values())
                .filter(stock -> !ORIGINAL_PICKUPS.contains(stock) && !stock.weaponId().getPath().equals("ryno"))
                .filter(stock -> stock.ammo().isPresent() && stock.weapon().isPresent())
                .toList();
        if (additionalStock.isEmpty()) {
            h.succeed();
            return;
        }

        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(4, 3, 4));
        var at = Vec3.atBottomCenterOf(pos);
        var state = RacMcBlocks.crate(Rac1Crates.AMMO).get().defaultBlockState();
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        var observer = viewer(level, at.add(2, 0, 0), true);
        var profile = new GameProfile(UUID.randomUUID(), "ammo-route-probe");
        var client = ClientInformation.createDefault();
        var collector = new ServerPlayer(level.getServer(), level, profile, client);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        var players = level.getServer().getPlayerList();
        NetworkRegistry.configureMockConnection(connection);
        players.placeNewPlayer(connection, collector, new CommonListenerCookie(profile, 0, client, false, ConnectionType.NEOFORGE));
        try {
            collector.setGameMode(GameType.SURVIVAL);
            collector.setPos(at);
            allowFixtureChunk(observer, at);
            var inventory = collector.getInventory();
            for (var stock : additionalStock) {
                observer.packets.clear();
                inventory.clearContent();
                inventory.setItem(0, new ItemStack(stock.weapon().orElseThrow()));
                var ammo = stock.ammo().orElseThrow();
                level.setBlockAndUpdate(pos, state);
                Rac1CrateRewards.destroy(level, pos, state, collector);
                var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1));
                h.assertTrue(level.getBlockState(pos).isAir() && drops.size() == 1,
                        stock.name() + " must route exactly one ordinary crate stack");
                var drop = drops.getFirst();
                var velocity = drop.getDeltaMovement();
                int units = drop.getItem().getCount();
                h.assertTrue(drop.getType() == EntityType.ITEM && drop.getItem().is(ammo)
                        && (units == stock.pickupUnits() || units == 2 * stock.pickupUnits())
                        && drop.getTarget() == null && drop.hasPickUpDelay(), stock.name() + " changed native payout or admission");
                h.assertTrue(drop.position().equals(at) && drop.getGravity() == .04 && velocity.y == .2
                        && Math.abs(velocity.x) <= .1 && Math.abs(velocity.z) <= .1
                        && !Rac1CrateAmmoDrop.isMarked(drop), stock.name() + " did not keep native launch and motion");
                h.assertTrue(level.getChunkSource().chunkMap.getPlayersWatching(drop).contains(observer.player)
                        && !observer.hasOriginAfterSpawn(drop.getId()), stock.name() + " sent optional crate origin to its tracker");

                drop.playerTouch(collector);
                h.assertTrue(stock.count(inventory) == 0 && !drop.isRemoved(), stock.name() + " bypassed the default pickup delay");
                drop.setNoPickUpDelay();
                drop.playerTouch(collector);
                var nativeTakes = observer.nativeTakePackets();
                h.assertTrue(drop.isRemoved() && stock.count(inventory) == units && observer.takes().isEmpty()
                        && nativeTakes.size() == 1, stock.name() + " did not pay the full stack with one native take");
                var take = nativeTakes.getFirst();
                h.assertTrue(take.getItemId() == drop.getId() && take.getPlayerId() == collector.getId()
                        && take.getAmount() == units, stock.name() + " native take announced the wrong pickup");
            }
        } finally {
            players.remove(collector);
            channel.finishAndReleaseAll();
            level.removePlayerImmediately(observer.player, Entity.RemovalReason.DISCARDED);
            observer.channel.finishAndReleaseAll();
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "ranged_ammo_merge")
    public static void legacyStacksMergeNormallyAndCrateSpawnVetoDoesNotRetry(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(4, 3, 4));
        var at = Vec3.atBottomCenterOf(pos);
        var ammo = RacMcItems.BLASTER_AMMO.get();
        for (boolean nativeWins : new boolean[]{true, false}) {
            var crate = Rac1CrateAmmoDrop.create(level, at, new ItemStack(ammo, nativeWins ? 4 : 20), UUID.randomUUID());
            var nativeItem = new ItemEntity(level, at.x, at.y, at.z, new ItemStack(ammo, nativeWins ? 20 : 4), 0, 0, 0);
            nativeItem.load(nativeItem.saveWithoutId(new CompoundTag()));
            h.assertTrue(!Rac1CrateAmmoDrop.isMarked(nativeItem), "Old/tossed stack got a crate marker");
            for (var entity : List.of(crate, nativeItem)) {
                entity.setNoGravity(true);
                entity.setDeltaMovement(Vec3.ZERO);
                level.addFreshEntity(entity);
            }
            nativeItem.setPickUpDelay(30);
            crate.tickCount = 40;
            crate.tick();
            var survivor = nativeWins ? nativeItem : crate;
            var consumed = nativeWins ? crate : nativeItem;
            h.assertTrue(survivor.isAlive() && consumed.isRemoved() && survivor.getItem().getCount() == 24
                    && survivor.hasPickUpDelay() && Rac1CrateAmmoDrop.isMarked(survivor) != nativeWins,
                    "Native merge winner, delay or component compatibility changed");
            survivor.discard();
        }

        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        var state = RacMcBlocks.crate(Rac1Crates.AMMO).get().defaultBlockState();
        level.setBlockAndUpdate(pos, state);
        int[] denied = {0};
        Consumer<EntityJoinLevelEvent> veto = event -> {
            if (event.getEntity() instanceof ItemEntity item && Rac1CrateAmmoDrop.isMarked(item)
                    && item.position().equals(at)) {
                denied[0]++;
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(veto);
        try {
            Rac1CrateRewards.destroy(level, pos, state, null);
            Rac1CrateRewards.destroy(level, pos, state, null);
            h.assertTrue(denied[0] == 1 && level.getBlockState(pos).isAir()
                    && level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1)).isEmpty(),
                    "Spawn veto was retried or left an active item");
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
        }
        h.succeed();
    }

    private static Viewer viewer(ServerLevel level, Vec3 point, boolean optional) {
        var profile = new GameProfile(UUID.randomUUID(), "ammo-probe");
        var player = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        if (optional) {
            var spawn = Rac1AmmoPresentationNetwork.CrateOrigin.TYPE.id();
            var take = Rac1AmmoPresentationNetwork.Take.TYPE.id();
            ChannelAttributes.setPayloadSetup(connection, new NetworkPayloadSetup(Map.of(ConnectionProtocol.PLAY,
                    Map.of(spawn, new NetworkChannel(spawn, "1"), take, new NetworkChannel(take, "1")))));
        }
        var packets = new ArrayList<Packet<?>>();
        player.connection = new ServerGamePacketListenerImpl(level.getServer(), connection, player,
                CommonListenerCookie.createInitial(profile, false)) {
            @Override public void send(Packet<?> packet) { packets.add(packet); }
        };
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(point);
        level.addNewPlayer(player);
        player.setChunkTrackingView(ChunkTrackingView.of(player.chunkPosition(), 4));
        return new Viewer(player, channel, packets);
    }

    private static void allowFixtureChunk(Viewer viewer, Vec3 point) {
        // In-memory viewers have no chunk acknowledgements. Allow real pairing of this loaded test chunk.
        var chunk = new ChunkPos(BlockPos.containing(point));
        if (viewer.player.connection.chunkSender.isPending(chunk.toLong())) {
            viewer.player.connection.chunkSender.dropChunk(viewer.player, chunk);
        }
    }

    private record Viewer(ServerPlayer player, EmbeddedChannel channel, List<Packet<?>> packets) {
        boolean hasOriginAfterSpawn(int id) {
            for (var packet : packets) {
                if (!(packet instanceof ClientboundBundlePacket bundle)) continue;
                boolean seenSpawn = false;
                for (var entry : bundle.subPackets()) {
                    if (entry instanceof ClientboundAddEntityPacket add && add.getId() == id) seenSpawn = true;
                    if (entry instanceof ClientboundCustomPayloadPacket custom
                            && custom.payload() instanceof Rac1AmmoPresentationNetwork.CrateOrigin origin
                            && origin.itemId() == id) return seenSpawn;
                }
            }
            return false;
        }

        List<Rac1AmmoPresentationNetwork.Take> takes() {
            return packets.stream().filter(ClientboundCustomPayloadPacket.class::isInstance)
                    .map(ClientboundCustomPayloadPacket.class::cast).map(ClientboundCustomPayloadPacket::payload)
                    .filter(Rac1AmmoPresentationNetwork.Take.class::isInstance)
                    .map(Rac1AmmoPresentationNetwork.Take.class::cast).toList();
        }

        long nativeTakes() {
            return nativeTakePackets().size();
        }

        List<ClientboundTakeItemEntityPacket> nativeTakePackets() {
            return packets.stream().filter(ClientboundTakeItemEntityPacket.class::isInstance)
                    .map(ClientboundTakeItemEntityPacket.class::cast).toList();
        }
    }
}
