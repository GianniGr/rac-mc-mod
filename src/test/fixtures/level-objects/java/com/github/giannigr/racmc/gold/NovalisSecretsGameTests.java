package com.github.giannigr.racmc.gold;

import static com.github.giannigr.racmc.novalis.NovalisGoldBoltSites.SITES;

import com.github.giannigr.racmc.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.asset.level.Rac1MobyPlacement;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.iso.Rac1MediaManager;
import com.github.giannigr.racmc.loot.NovalisLooseBolts;
import com.github.giannigr.racmc.loot.Rac1BoltLedger;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionMedia;
import com.github.giannigr.racmc.worldgen.Rac1AuthoredObjects;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** An isolated Novalis-dimension fixture using the verified exterior mesh and exact retail anchors. */
@GameTestHolder("racmc_authored_test")
@PrefixGameTestTemplate(false)
public final class NovalisSecretsGameTests {
    private NovalisSecretsGameTests() {}

    @GameTest(template = "empty", batch = "novalis_secrets", timeoutTicks = 200)
    public static void originalPickupsAndRestart(GameTestHelper test) throws Exception {
        var level = test.getLevel().getServer().getLevel(NovalisLevel.LEVEL);
        test.assertTrue(level != null, "Missing isolated Novalis dimension");
        var edition = System.getProperty("racmc.authoredEdition");
        var source = System.getenv(edition.startsWith("NTSC")
                ? "RACMC_COLLISION_NTSC_ISO" : "RACMC_COLLISION_PAL_ISO");
        try (var manager = new Rac1MediaManager(new Rac1DiscValidator(), Path.of("unused-selection.properties"))) {
            manager.verifyTemporarily(Path.of(source)).get();
            try (var lease = manager.leaseCurrent()) {
                test.assertTrue(lease.revision().name().equals(edition), "Wrong admitted edition");
                var ids = new ArrayList<>(SITES.stream().map(site -> site.row()).toList());
                ids.addAll(NovalisLooseBolts.SITES.stream().map(site -> site.row()).toList());
                var rows = Rac1MobyPlacement.read(lease, Rac1ArtLevel.NOVALIS, ids);
                for (int i = 0; i < ids.size(); i++) {
                    var row = rows.get(i);
                    var anchor = row.worldAnchor(NovalisLevel.EXTERIOR_COLLISION.transform());
                    boolean gold = i < SITES.size();
                    var expected = gold ? SITES.get(i).origin() : NovalisLooseBolts.SITES.get(i - SITES.size()).origin();
                    test.assertTrue(row.classId() == (gold ? 1134 : 13) && anchor.distanceTo(expected) < .00001,
                            "Wrong verified placement " + row.row());
                }
            }
            LevelTriangleMeshes.register(level, NovalisCollisionMedia.load(manager::leaseCurrent).mesh());
        }

        var mesh = LevelTriangleMeshes.get(level).orElseThrow();
        boolean read = "read".equals(System.getProperty("racmc.authoredStage"));
        try (var survival = new Actor(level, 15801, GameType.SURVIVAL);
             var creative = new Actor(level, 15802, GameType.CREATIVE)) {
            for (var site : SITES) {
                var anchor = site.pickupPoint();
                var cell = BlockPos.containing(anchor);
                var floor = mesh.clip(anchor, anchor.add(0, -1, 0)).orElseThrow().point();
                var feet = floor.add(0, .01, 0);
                test.assertFalse(mesh.overlaps(new AABB(feet.add(-.3, 0, -.3), feet.add(.3, 1.8, .3))),
                        "Exact standing witness intersects retail terrain at row " + site.row());
                load(level, cell);
                survival.player.setPos(feet);
                creative.player.setPos(feet);
                if (!read) {
                    level.setBlockAndUpdate(cell, Blocks.GLASS.defaultBlockState());
                    survival.tick();
                    creative.tick();
                    test.assertTrue(level.getBlockState(cell).is(Blocks.GLASS)
                                    && !progress(level).owns(survival.player.getUUID(), site.receipt())
                                    && !progress(level).owns(creative.player.getUUID(), site.receipt()),
                            "An edit at the authored site admitted a pickup");
                    level.removeBlock(cell, false);
                    test.assertTrue(Rac1AuthoredObjects.clearOriginal(level, site.clearance()), "Real site not clear");
                }
                for (var actor : List.of(survival, creative)) {
                    int before = progress(level).count(actor.player.getUUID());
                    actor.tick();
                    actor.tick();
                    test.assertTrue(progress(level).owns(actor.player.getUUID(), site.receipt())
                                    && progress(level).count(actor.player.getUUID()) == before + (read ? 0 : 1)
                                    && level.getBlockState(cell).isAir(),
                            "Persistent personal collection failed for " + actor.player.gameMode.getGameModeForPlayer()
                                    + " at " + site.row());
                }
            }
            var ledger = Rac1BoltLedger.get(level);
            var loose = NovalisLooseBolts.SITES.getFirst();
            var looseCell = BlockPos.containing(loose.origin());
            load(level, looseCell);
            if (!read) {
                survival.player.setPos(loose.origin());
                level.addNewPlayer(survival.player);
                NovalisLooseBolts.tick(new LevelTickEvent.Post(() -> true, level));
                test.assertTrue(ledger.pickup(loose.receipt()) == null, "Enrollment overlapped a player");
                survival.player.setPos(loose.origin().add(0, 0, 2));
                NovalisLooseBolts.tick(new LevelTickEvent.Post(() -> true, level));
                test.assertTrue(ledger.pickup(loose.receipt()) != null && ledger.collect(loose.receipt(), survival.player),
                        "Landing pickup did not credit the ordinary wallet");
                level.setBlockAndUpdate(looseCell, Blocks.GLASS.defaultBlockState());
            }
            NovalisLooseBolts.tick(new LevelTickEvent.Post(() -> true, level));
            test.assertTrue(ledger.pickup(loose.receipt()) == null
                            && ledger.balance(survival.player.getUUID()) == 1
                            && level.getBlockState(looseCell).is(Blocks.GLASS),
                    "Loose pickup restocked or changed the retained edit");
        }
        test.succeed();
    }

    private static Rac1GoldBoltProgress progress(ServerLevel level) {
        return Rac1GoldBoltProgress.get(level);
    }

    private static void load(ServerLevel level, BlockPos center) {
        for (int x : new int[] {-2, 2}) {
            for (int z : new int[] {-2, 2}) level.getChunkAt(center.offset(x, 0, z));
        }
    }

    private static final class Actor implements AutoCloseable {
        final ServerPlayer player;
        final EmbeddedChannel channel;

        Actor(ServerLevel level, long id, GameType mode) {
            var profile = new GameProfile(new UUID(0, id), "p158-" + id);
            var cookie = CommonListenerCookie.createInitial(profile, false);
            var connection = new Connection(PacketFlow.SERVERBOUND);
            channel = new EmbeddedChannel(connection);
            NetworkRegistry.configureMockConnection(connection);
            player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
            player.connection = new ServerGamePacketListenerImpl(level.getServer(), connection, player, cookie);
            player.setGameMode(mode);
        }

        void tick() {
            NovalisGoldBolts.tick(new PlayerTickEvent.Post(player));
            channel.flushOutbound();
            channel.runPendingTasks();
            while (channel.readOutbound() != null) {
                // Consume packets without a client or a socket.
            }
        }

        @Override public void close() {
            player.discard();
            channel.finishAndReleaseAll();
        }
    }
}
