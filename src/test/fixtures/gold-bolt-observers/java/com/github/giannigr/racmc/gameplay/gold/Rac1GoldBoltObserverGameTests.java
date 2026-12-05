package com.github.giannigr.racmc.gameplay.gold;

import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork.CountSnapshot;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork.PickupFeedback;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork.SpendableSnapshot;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork.StageEnded;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltObserverNetwork.End;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltObserverNetwork.Key;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltObserverNetwork.Start;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundChunkBatchFinishedPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** Native server tracking and pickup with embedded play listeners; no game client or disc. */
@GameTestHolder("racmc_gold_observers")
@PrefixGameTestTemplate(false)
public final class Rac1GoldBoltObserverGameTests {
    private Rac1GoldBoltObserverGameTests() {}

    @GameTest(template = "empty", timeoutTicks = 300)
    public static void nativeTrackingKeepsPickupPrivateAndPairsLateObservers(GameTestHelper h) {
        var level = h.getLevel();
        level.getServer().getPlayerList().setViewDistance(2);
        var site = h.absolutePos(new BlockPos(2, 2, 2));
        var owner = new Actor(level, "gold_owner", site);
        var observer = new Actor(level, "gold_watcher", site.east(4));
        var late = new Actor(level, "gold_late", site.east(96));
        var watched = new ArrayList<Start>();
        var lateTraffic = new ArrayList<Object>();
        h.startSequence()
                .thenWaitUntil(() -> {
                    owner.pump();
                    observer.pump();
                    late.pump();
                    h.assertTrue(watches(level, owner, observer) && !watches(level, owner, late),
                            "Expected only one native watcher before pickup");
                })
                .thenExecute(() -> {
                    owner.at(site);
                    owner.player.setOnGround(true);
                    var state = RacMcBlocks.GOLD_BOLT.get().defaultBlockState();
                    level.setBlockAndUpdate(site, state);
                    var original = (Rac1GoldBoltBlockEntity) level.getBlockEntity(site);
                    Rac1GoldBoltBlockEntity.tick(level, site, state, original);
                    var ownerTraffic = owner.drain();
                    var observerTraffic = observer.drain();
                    var untrackedTraffic = late.drain();
                     var privateFeedback = only(h, ownerTraffic, PickupFeedback.class);
                     h.assertTrue(privateFeedback.count() == 1 && privateFeedback.stage() != null
                                     && only(h, ownerTraffic, SpendableSnapshot.class).balance() == 1
                                     && level.getBlockState(site).isAir(),
                            "Native transaction did not consume and stage exactly one Gold Bolt");
                    var start = only(h, observerTraffic, Start.class);
                    watched.add(start);
                    var accepted = privateFeedback.stage();
                    h.assertTrue(start.key().equals(new Key(accepted.dimension(), owner.player.getId(),
                                    owner.player.getUUID(), accepted.incarnation(), accepted.startTick()))
                                    && start.site().equals(site) && start.serverTick() == accepted.startTick(),
                            "Observer did not receive the exact accepted world stage");
                    h.assertTrue(ownerTraffic.stream().noneMatch(Start.class::isInstance)
                                    && untrackedTraffic.stream().noneMatch(Start.class::isInstance)
                                    && !hasPrivate(observerTraffic) && !hasPrivate(untrackedTraffic)
                                    && Rac1GoldBoltProgress.get(level).count(observer.player.getUUID()) == 0,
                            "Public start reached the owner or private feedback reached a watcher");
                    h.assertTrue(Rac1GoldBoltStage.blocks(owner.player) && !Rac1GoldBoltStage.blocks(observer.player),
                            "The movement guard did not stay with the owner");
                })
                .thenIdle(6)
                .thenExecute(() -> late.at(site.west(4)))
                .thenWaitUntil(() -> {
                    lateTraffic.addAll(late.pump());
                    h.assertTrue(lateTraffic.stream().anyMatch(Start.class::isInstance), "Missing late stage");
                })
                .thenExecute(() -> {
                    var start = watched.getFirst();
                    var resumed = only(h, lateTraffic, Start.class);
                    h.assertTrue(resumed.key().equals(start.key()) && resumed.serverTick() >= start.serverTick() + 6
                                    && !hasPrivate(lateTraffic),
                            "Late pairing did not advance the exact public stage");
                    int spawn = lateTraffic.indexOf(new Spawn(owner.player.getId()));
                    h.assertTrue(spawn >= 0 && spawn < lateTraffic.indexOf(resumed),
                            "Late public stage did not follow the native player spawn");
                    owner.close();
                    for (var watcher : List.of(observer, late)) {
                        var traffic = watcher.drain();
                        var end = only(h, traffic, End.class);
                        h.assertTrue(end.key().equals(start.key()) && !hasPrivate(traffic)
                                        && traffic.stream().anyMatch(packet ->
                                                packet instanceof ClientboundRemoveEntitiesPacket remove
                                                        && remove.getEntityIds().contains(start.key().entityId())),
                                "Actor logout did not retire the exact public stage and native entity");
                        watcher.close();
                    }
                    System.out.printf("P120 native Gold Bolt trace: one private award, one initial watcher, "
                            + "late watcher at age %d, matching public ends and native removals%n",
                            resumed.serverTick() - start.serverTick());
                })
                .thenSucceed();
    }

    private static boolean watches(ServerLevel level, Actor owner, Actor observer) {
        return level.getChunkSource().chunkMap.getPlayersWatching(owner.player).contains(observer.player);
    }

    private static boolean hasPrivate(List<Object> traffic) {
        return traffic.stream().anyMatch(p -> p instanceof CountSnapshot || p instanceof SpendableSnapshot
                || p instanceof PickupFeedback || p instanceof StageEnded);
    }

    private static <T> T only(GameTestHelper h, List<Object> traffic, Class<T> type) {
        var found = traffic.stream().filter(type::isInstance).map(type::cast).toList();
        h.assertTrue(found.size() == 1, "Expected one " + type.getSimpleName() + ", found " + found);
        return found.getFirst();
    }

    private record Spawn(int id) {}

    private static final class Actor {
        final ServerPlayer player;
        final EmbeddedChannel channel;

        Actor(ServerLevel level, String name, BlockPos pos) {
            var profile = new GameProfile(UUID.randomUUID(), name);
            var client = ClientInformation.createDefault();
            player = new ServerPlayer(level.getServer(), level, profile, client);
            var connection = new Connection(PacketFlow.SERVERBOUND);
            channel = new EmbeddedChannel(connection);
            NetworkRegistry.configureMockConnection(connection);
            level.getServer().getPlayerList().placeNewPlayer(connection, player,
                    new CommonListenerCookie(profile, 0, client, false, ConnectionType.NEOFORGE));
            drain(); // Initial owner-only zero-count snapshot is expected at login.
            at(pos);
        }

        void at(BlockPos pos) {
            player.serverLevel().setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
            player.setPos(Vec3.atBottomCenterOf(pos));
            player.setDeltaMovement(Vec3.ZERO);
            player.serverLevel().getChunkSource().move(player);
        }

        List<Object> pump() {
            player.connection.chunkSender.sendNextChunks(player);
            player.serverLevel().getChunkSource().move(player);
            return drain();
        }

        List<Object> drain() {
            // GameTests run before the server's end-of-tick packet flush.
            channel.flushOutbound();
            channel.runPendingTasks();
            var traffic = new ArrayList<>();
            Object packet;
            while ((packet = channel.readOutbound()) != null) {
                if (packet instanceof ClientboundChunkBatchFinishedPacket) {
                    player.connection.chunkSender.onChunkBatchReceivedByClient(64);
                } else if (packet instanceof ClientboundPlayerPositionPacket position) {
                    player.connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(position.getId()));
                } else if (packet instanceof ClientboundCustomPayloadPacket custom) {
                    traffic.add(custom.payload());
                } else if (packet instanceof ClientboundBundlePacket bundle) {
                    for (var sub : bundle.subPackets()) if (sub instanceof ClientboundAddEntityPacket add) {
                        traffic.add(new Spawn(add.getId()));
                    }
                } else if (packet instanceof ClientboundRemoveEntitiesPacket) {
                    traffic.add(packet);
                }
            }
            return traffic;
        }

        void close() {
            player.serverLevel().getServer().getPlayerList().remove(player);
            channel.finishAndReleaseAll();
        }
    }
}
