package com.github.giannigr.racmc.gameplay.gold;

import static com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldBoltSites.SITES;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1MobyPlacement;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.gameplay.loot.NovalisLooseBolts;
import com.github.giannigr.racmc.gameplay.loot.NovalisAmmoCrate;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import com.github.giannigr.racmc.gameplay.loot.Rac1CrateAmmoDrop;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionMedia;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainGenerator;
import com.github.giannigr.racmc.gameplay.worldgen.Rac1AuthoredObjects;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ChunkPos;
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
                    // The shared site stores the pickup 0.45 blocks above the retail placement pivot.
                    var expected = gold ? SITES.get(i).pickupPoint().subtract(0, .45, 0)
                            : NovalisLooseBolts.SITES.get(i - SITES.size()).origin();
                    test.assertTrue(row.classId() == (gold ? 1134 : 13) && anchor.distanceTo(expected) < .00001,
                            "Wrong verified placement " + row.row());
                }
                var crate = Rac1MobyPlacement.read(lease, Rac1ArtLevel.NOVALIS, List.of(NovalisAmmoCrate.ROW)).getFirst();
                test.assertTrue(crate.classId() == 511 && crate.visitFlags() == 4
                        && crate.sourcePose().xx() == 1 && crate.sourcePose().yy() == 1 && crate.sourcePose().zz() == 1
                        && crate.worldAnchor(NovalisLevel.EXTERIOR_COLLISION.transform())
                                .distanceTo(NovalisAmmoCrate.ORIGIN) < .000001, "Wrong retail crate placement");
                System.out.printf("%s row 550 affine: %s%n", edition, crate.sourcePose());
                var art = Rac1AssetExtractor.readCrateAsset(Rac1LevelAssets.load(lease, 1), Rac1Crates.AMMO);
                var fit = com.github.giannigr.racmc.content.block.Rac1CrateFit.place(art.mesh());
                test.assertTrue(Math.abs(fit.scale() - 1) < .001 && Math.abs(fit.offsetY()) < .001
                        && Math.abs(fit.offsetX()) < .001 && Math.abs(fit.offsetZ()) < .001
                        && art.textures().length > 0, "Retail crate art does not fit the matching carrier");
            }
            var profile = NovalisExteriorProfile.MARKERS_ONLY;
            var identity = new NovalisCollisionIdentity(profile.version(), profile.digests().iterator().next());
            var prepared = NovalisCollisionMedia.loadMatching(manager::leaseCurrent,
                    Map.of(NovalisLevel.LEVEL, identity)).get(NovalisLevel.LEVEL);
            prepared.attach(level);
            var reference = level.getServer().getLevel(ResourceKey.create(Registries.DIMENSION,
                    ResourceLocation.fromNamespaceAndPath("racmc_authored_test", "generator")));
            var generator = (NovalisTerrainGenerator) reference.getChunkSource().getGenerator();
            generator.enableOriginal(prepared.profile(), prepared.identity());
            for (int z : new int[] {35, 36}) {
                var states = generator.authoredColumn(5, z, 66, 68);
                test.assertTrue(states[0].isAir() && states[1].isAir(),
                        "Production original generation occupies the crate footprint at Z=" + z);
            }
        }

        boolean read = "read".equals(System.getProperty("racmc.authoredStage"));
        var cell = BlockPos.containing(NovalisAmmoCrate.ORIGIN);
        var chunk = new ChunkPos(cell);
        NovalisAmmoCrate.enroll(new LevelTickEvent.Post(() -> true, level));
        test.assertTrue(!level.hasChunkAt(cell), "Crate enrollment forced a load");
        load(level, cell);
        if (!read) level.setBlockAndUpdate(cell, Blocks.GLASS.defaultBlockState());
        level.setChunkForced(chunk.x, chunk.z, true);
        test.startSequence().thenWaitUntil(() -> test.assertTrue(
                level.isPositionEntityTicking(cell) && level.areEntitiesLoaded(chunk.toLong()),
                "Row 550 chunk has not admitted entities")).thenExecute(() -> {
            try {
                checkOriginalObjects(test, level, read, edition.startsWith("NTSC"));
            } finally {
                level.setChunkForced(chunk.x, chunk.z, false);
            }
        }).thenSucceed();
    }

    private static void checkOriginalObjects(GameTestHelper test, ServerLevel level, boolean read, boolean creativeAttack) {
        var mesh = LevelTriangleMeshes.get(level).orElseThrow();
        try (var survival = new Actor(level, 15801, GameType.SURVIVAL);
             var creative = new Actor(level, 15802, GameType.CREATIVE)) {
            checkAmmoCrate(test, level, read, survival, creative, creativeAttack);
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
    }

    private static void checkAmmoCrate(GameTestHelper test, ServerLevel level, boolean read,
                                       Actor survival, Actor creative, boolean creativeAttack) {
        var id = UUID.nameUUIDFromBytes("racmc:novalis/1/moby/550".getBytes(StandardCharsets.UTF_8));
        var origin = NovalisAmmoCrate.ORIGIN;
        var cell = BlockPos.containing(origin);
        var tick = new LevelTickEvent.Post(() -> true, level);
        if (read) {
            NovalisAmmoCrate.enroll(tick);
            test.assertTrue(level.getEntity(id) == null && level.getBlockState(cell).is(Blocks.GLASS),
                    "Used crate or saved edit did not survive reload");
            level.removeBlock(cell, false);
            NovalisAmmoCrate.enroll(tick);
            test.assertTrue(level.getEntity(id) == null, "Used marker was only hidden by the edit");
            return;
        }
        NovalisAmmoCrate.enroll(tick);
        test.assertTrue(level.getEntity(id) == null && level.getBlockState(cell).is(Blocks.GLASS),
                "Ammo crate overwrote an occupied cell");
        creative.player.setPos(origin);
        level.addNewPlayer(creative.player);
        level.removeBlock(cell, false);
        NovalisAmmoCrate.enroll(tick);
        test.assertTrue(level.getEntity(id) == null, "Ammo crate enrolled inside a player");
        var mesh = LevelTriangleMeshes.get(level).orElseThrow();
        var witness = List.of(new Vec3(1.5, 0, 0), new Vec3(-1.5, 0, 0),
                        new Vec3(0, 0, 1.5), new Vec3(0, 0, -1.5)).stream()
                .map(shift -> origin.add(shift))
                .map(at -> mesh.clip(at.add(0, .4, 0), at.add(0, -1, 0)).orElse(null))
                .filter(hit -> hit != null && hit.normal().y > .7)
                .map(hit -> hit.point().add(0, .01, 0))
                .filter(feet -> !mesh.overlaps(new AABB(feet.add(-.3, 0, -.3), feet.add(.3, 1.8, .3)))
                        && mesh.clip(feet.add(0, 1.62, 0), origin.add(0, .375, 0)).isEmpty())
                .findFirst().orElseThrow(() -> new IllegalStateException("No local attack witness at row 550"));
        creative.player.setPos(witness);
        survival.player.setPos(witness);
        test.assertTrue(Rac1AuthoredObjects.clearOriginal(level,
                new AABB(origin.add(-.375, 0, -.375), origin.add(.375, .75, .375))), "Exact crate body not clear");
        NovalisAmmoCrate.enroll(tick);
        var original = level.getEntity(id);
        test.assertTrue(original instanceof NovalisAmmoCrate && original.position().equals(origin)
                        && original.canBeCollidedWith() && original.isPickable()
                        && original.getBoundingBox().getYsize() == NovalisAmmoCrate.SIZE,
                "Exact authored crate was not a native collidable target");
        level.setBlockAndUpdate(cell, Blocks.GLASS.defaultBlockState());
        NovalisAmmoCrate.enroll(tick);
        test.assertTrue(original.isRemoved() && level.getBlockState(cell).is(Blocks.GLASS),
                "Editing the enrolled crate cell did not withdraw its view");
        level.removeBlock(cell, false);
        NovalisAmmoCrate.enroll(tick);
        var next = level.getEntity(id);
        test.assertTrue(next instanceof NovalisAmmoCrate && next != original && level.getBlockState(cell).isAir(),
                "Pending crate did not return intact after the edit cleared");
        var attacker = creativeAttack ? creative.player : survival.player;
        attacker.attack(original);
        attacker.attack(next);
        attacker.attack(next);
        var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(origin, origin).inflate(2), Rac1CrateAmmoDrop::isMarked);
        test.assertTrue(next.isRemoved() && drops.size() == 1 && drops.getFirst().position().equals(origin),
                "Native attack did not yield one marked ammo drop at the exact origin");
        NovalisAmmoCrate.enroll(tick);
        test.assertTrue(level.getEntity(id) == null && level.getBlockState(cell).isAir(),
                "Removed carrier restocked or left a block");
        level.setBlockAndUpdate(cell, Blocks.GLASS.defaultBlockState());
        System.out.printf("row 550 %s native attack from %s; exact body %s; one native ammo drop%n",
                attacker.gameMode.getGameModeForPlayer(), witness, next.getBoundingBox());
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
            Rac1AuthoredGoldBolts.tick(new PlayerTickEvent.Post(player));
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
