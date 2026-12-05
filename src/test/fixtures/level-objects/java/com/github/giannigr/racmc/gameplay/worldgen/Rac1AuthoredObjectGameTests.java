package com.github.giannigr.racmc.gameplay.worldgen;

import static com.github.giannigr.racmc.gameplay.worldgen.Rac1AuthoredObjects.*;
import static com.github.giannigr.racmc.gameplay.worldgen.Rac1AuthoredWallHits.Contact.*;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CollisionProfile;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1MobyPlacement;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.content.block.Rac1CrateBlockEntity;
import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import com.github.giannigr.racmc.gameplay.loot.Rac1CrateAmmoDrop;
import com.github.giannigr.racmc.gameplay.loot.Rac1CrateRewards;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.mojang.authlib.GameProfile;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("racmc_authored_test")
@PrefixGameTestTemplate(false)
public final class Rac1AuthoredObjectGameTests {
    private static final String NS = "racmc_authored_test";
    private static final ResourceKey<Level> ALTERNATE = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(NS, "alternate"));
    private static final Rac1CollisionProfile.Transform NATIVE = new Rac1CollisionProfile.Transform(
            NovalisLevel.SOURCE_ORIGIN, new Vec3(4.5, 65, 4.5), 1, 90);

    private Rac1AuthoredObjectGameTests() {}

    @GameTest(template = "empty", batch = "authored", timeoutTicks = 200)
    public static void authoredRowsAndRestart(GameTestHelper test) throws Exception {
        var original = test.getLevel();
        var nativeWorld = original.getServer().getLevel(ALTERNATE);
        test.assertTrue(original.getServer() instanceof GameTestServer && nativeWorld != null,
                "A private two-dimension GameTestServer is required");

        String edition = System.getProperty("racmc.authoredEdition");
        String selection = System.getenv(edition.startsWith("NTSC")
                ? "RACMC_COLLISION_NTSC_ISO" : "RACMC_COLLISION_PAL_ISO");
        List<Rac1MobyPlacement> rows;
        try (var manager = new Rac1MediaManager(new Rac1DiscValidator(), Path.of("unused-selection.properties"))) {
            manager.verifyTemporarily(Path.of(selection)).get();
            test.assertTrue(manager.isReady(), "Verified media admission failed");
            try (var lease = manager.leaseCurrent()) {
                test.assertTrue(lease.revision().name().equals(edition), "Wrong admitted edition");
                rows = Rac1MobyPlacement.read(lease, Rac1ArtLevel.NOVALIS, List.of(352, 550, 857));
                var collision = Rac1StaticCollision.load(lease, 1, NovalisLevel.EXTERIOR_COLLISION);
                LevelTriangleMeshes.register(original, collision.mesh());
            }
        }
        test.assertTrue(rows.stream().map(Rac1MobyPlacement::classId).toList().equals(List.of(500, 511, 729))
                && rows.stream().map(Rac1MobyPlacement::visitFlags).toList().equals(List.of(0xC, 0x4, 0)),
                "L01 rows no longer match the scoped retail survey");
        var transform = NovalisLevel.EXTERIOR_COLLISION.transform();
        var bolt = outsideTerrain(original, body(rows.get(0), transform));
        var ammo = outsideTerrain(original, body(rows.get(1), transform));
        var wall = outsideTerrain(original, body(rows.get(2), transform));
        var nativeBolt = body(rows.get(0), NATIVE);
        var nativeWall = body(rows.get(2), NATIVE);
        System.out.printf("%s L01 352/550/857: original %s %s %s; native %s %s%n", edition,
                bolt.site.anchor(), ammo.site.anchor(), wall.site.anchor(), nativeBolt.site.anchor(), nativeWall.site.anchor());

        // Only fixture setup loads these chunks. Enrollment is tested separately with unloaded cells.
        for (var body : List.of(bolt, ammo, wall)) original.getChunkAt(body.site.anchor());
        for (var body : List.of(nativeBolt, nativeWall)) nativeWorld.getChunkAt(body.site.anchor());
        if ("read".equals(System.getProperty("racmc.authoredStage"))) {
            checkRestart(test, original, nativeWorld, bolt, ammo, wall, nativeBolt, nativeWall);
            return;
        }

        var remote = new BlockPos(1_000_000, 70, 1_000_000);
        var noLoad = new Key(1, 1_000);
        var remoteSite = new Site(remote, bolt.site.body(), List.of(BlockPos.ZERO), Policy.CRATE);
        test.assertFalse(loaded(original, remote) || install(original, noLoad, remoteSite)
                || loaded(original, remote), "Enrollment loaded an unavailable chunk");
        test.assertTrue(inspect(original, noLoad).phase() == Phase.INSTALLED, "Failed admission was not retryable");

        original.setBlockAndUpdate(bolt.site.anchor(), Blocks.GLASS.defaultBlockState());
        floor(original, bolt);
        test.assertFalse(install(original, bolt.key, bolt.site), "Initial admission overwrote an edit");
        test.assertTrue(original.getBlockState(bolt.site.anchor()).is(Blocks.GLASS), "Initial edit was replaced");
        original.removeBlock(bolt.site.anchor(), false);
        for (var body : List.of(bolt, ammo, wall)) place(test, original, body);
        for (var body : List.of(nativeBolt, nativeWall)) place(test, nativeWorld, body);
        test.assertFalse(install(original, bolt.key, nativeBolt.site), "Another instance relocated a stable key");
        test.assertFalse(install(original, new Key(1, 1_001), bolt.site), "A second key reused a reserved cell");
        test.assertTrue(!inspect(original, bolt.key).incarnation().equals(inspect(nativeWorld, bolt.key).incarnation()),
                "Separate dimensions shared an incarnation");

        UUID boltId = inspect(original, bolt.key).incarnation();
        UUID ammoId = inspect(original, ammo.key).incarnation();
        UUID wallId = inspect(original, wall.key).incarnation();
        test.assertTrue(breakCrate(original, bolt) && !breakCrate(original, bolt), "Bolt retry was accepted");
        test.assertTrue(rewardCount(original, boltId) == 1 && pickupCount(original) > 0,
                "Bolt crate did not use the ordinary bolt payout");
        test.assertTrue(breakCrate(original, ammo) && !breakCrate(original, ammo), "Ammo retry was accepted");
        var drops = original.getEntitiesOfClass(ItemEntity.class, new AABB(ammo.site.anchor()).inflate(2),
                Rac1CrateAmmoDrop::isMarked);
        test.assertTrue(drops.size() == 1 && rewardCount(original, ammoId) == 1, "Expected one real ammo drop");
        test.assertFalse(restockFixture(original, ammo.key, ammoId), "Persistent crate was eligible for restock");

        var to = Vec3.atCenterOf(wall.site.anchor());
        var from = clearWallRay(test, original, wall);
        var ray = new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty());
        test.assertTrue(TriangleRays.hitsBlock(TriangleRays.clip(original, ray), wall.site.anchor()),
                "Installed native wall must also occlude the original-mode ray");
        test.assertFalse(strike(original, wall, wallId, MELEE, from, to)
                || strike(original, wall, UUID.randomUUID(), IMPACT, from, to)
                || strike(original, wall, wallId, IMPACT, to.add(0, 0, 12), to),
                "Wrong kind, stale incarnation, or overlong impact was accepted");
        test.assertTrue(strike(original, wall, wallId, IMPACT, from, to)
                && !strike(original, wall, wallId, IMPACT, from, to), "Wall impact did not consume exactly once");
        test.assertTrue(TriangleRays.misses(TriangleRays.clip(original, ray)) && rewardCount(original, wallId) == 0,
                "Wall left collision or touched the crate reward ledger");

        var first = visitor(original, bolt.site.anchor(), "first");
        var observer = visitor(original, bolt.site.anchor().east(3), "observer");
        original.players().addAll(List.of(first, observer));
        try {
            original.players().remove(first);
            test.assertFalse(restockFixture(original, bolt.key, boltId), "One departure reset a shared crate");
            test.assertTrue(inspect(original, bolt.key).phase() == Phase.BROKEN
                    && original.getBlockState(bolt.site.anchor()).isAir(), "Observer did not see the broken state");
            observe(test, original, bolt.site.anchor(), Blocks.AIR.defaultBlockState(), false);
        } finally {
            original.players().removeAll(List.of(first, observer));
        }
        original.setBlockAndUpdate(bolt.site.anchor().above(), Blocks.GLASS.defaultBlockState());
        test.assertFalse(restockFixture(original, bolt.key, boltId), "Obstructed clearance accepted restock");
        test.assertTrue(original.getBlockState(bolt.site.anchor().above()).is(Blocks.GLASS), "Restock overwrote edit");
        original.removeBlock(bolt.site.anchor().above(), false);
        test.assertTrue(restockFixture(original, bolt.key, boltId), "Clear explicit fixture restock was denied");
        UUID restocked = inspect(original, bolt.key).incarnation();
        test.assertTrue(!restocked.equals(boltId) && !restockFixture(original, bolt.key, boltId),
                "Restock replay reused an incarnation");
        test.assertTrue(breakCrate(original, bolt) && rewardCount(original, restocked) == 1
                && rewardCount(original, boltId) == 1, "A fresh incarnation did not earn exactly one payout");
        original.setBlockAndUpdate(bolt.site.anchor(), Blocks.GLASS.defaultBlockState());

        ordinaryAndFailedAdmission(test, nativeWorld, nativeBolt, ammo);
        System.out.println("Authored-object write: original/native collision, playback, fall/edit and receipts passed; normal save next");
        test.succeed();
    }

    private record Body(Key key, Site site) {}

    private static Body body(Rac1MobyPlacement placement, Rac1CollisionProfile.Transform transform) {
        var point = placement.worldAnchor(transform);
        // The fixture rounds upward to a supported native cell; it never activates retail placements.
        var pos = BlockPos.containing(point.x, Math.ceil(point.y), point.z);
        var site = switch (placement.classId()) {
            case 500 -> new Site(pos, RacMcBlocks.crate(Rac1Crates.BOLT).get().defaultBlockState(),
                    List.of(BlockPos.ZERO, BlockPos.ZERO.above()), Policy.FIXTURE_RESTOCK_CRATE);
            case 511 -> new Site(pos, RacMcBlocks.crate(Rac1Crates.AMMO).get().defaultBlockState(),
                    List.of(BlockPos.ZERO), Policy.CRATE);
            case 729 -> new Site(pos, Blocks.BARREL.defaultBlockState(), List.of(BlockPos.ZERO), Policy.IMPACT_WALL);
            default -> throw new IllegalArgumentException("Unscoped fixture class");
        };
        return new Body(Key.moby(placement), site);
    }

    private static void place(GameTestHelper test, ServerLevel level, Body body) {
        test.assertTrue(loaded(level, body.site.anchor()), "Fixture did not provision chunk for " + body);
        floor(level, body);
        test.assertTrue(install(level, body.key, body.site), "Failed admission for " + body);
        test.assertTrue(inspect(level, body.key).phase() == Phase.PRESENT
                && !install(level, body.key, body.site), "Enrollment did not produce one native body");
    }

    private static Body outsideTerrain(ServerLevel level, Body body) {
        var mesh = LevelTriangleMeshes.get(level).orElseThrow();
        for (int lift = 0; lift <= 5; lift++) {
            var anchor = body.site.anchor().above(lift);
            var site = new Site(anchor, body.site.body(), body.site.clearance(), body.site.policy());
            if (site.cells().stream().noneMatch(pos -> mesh.overlaps(new AABB(pos).deflate(1e-6)))) {
                if (lift > 0) System.out.printf("Fixture row %d: lifted %d cells above baked geometry%n",
                        body.key.row(), lift);
                return new Body(body.key, site);
            }
        }
        throw new IllegalStateException("No local clear fixture site at authored row " + body.key.row());
    }

    private static void floor(ServerLevel level, Body body) {
        level.setBlockAndUpdate(body.site.anchor().below(), Blocks.STONE.defaultBlockState());
    }

    private static boolean breakCrate(ServerLevel level, Body body) {
        return Rac1CrateRewards.destroy(level, body.site.anchor(), body.site.body(), null);
    }

    private static int rewardCount(ServerLevel level, UUID id) {
        return (int) Rac1BoltLedger.get(level).save(new CompoundTag(), level.registryAccess())
                .getList("rewarded", Tag.TAG_COMPOUND).stream()
                .filter(tag -> ((CompoundTag) tag).getUUID("id").equals(id)).count();
    }

    private static int pickupCount(ServerLevel level) {
        return Rac1BoltLedger.get(level).save(new CompoundTag(), level.registryAccess())
                .getList("pickups", Tag.TAG_COMPOUND).size();
    }

    private static ServerPlayer visitor(ServerLevel level, BlockPos pos, String name) {
        var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), name),
                ClientInformation.createDefault());
        player.setPos(Vec3.atBottomCenterOf(pos));
        return player;
    }

    private static Vec3 clearWallRay(GameTestHelper test, ServerLevel level, Body wall) {
        var center = Vec3.atCenterOf(wall.site.anchor());
        var mesh = LevelTriangleMeshes.get(level).orElseThrow();
        for (var shift : List.of(new Vec3(0, 0, -1.5), new Vec3(1.5, 0, 0), new Vec3(0, 1.5, 0))) {
            var from = center.add(shift);
            if (mesh.clip(from, center).isEmpty()) return from;
        }
        test.fail("Original baked terrain occludes every candidate wall witness");
        throw new AssertionError();
    }

    private static boolean strike(ServerLevel level, Body body, UUID id, Rac1AuthoredWallHits.Contact kind,
                                  Vec3 from, Vec3 to) {
        return Rac1AuthoredWallHits.strike(level, body.key, id, kind, from, to);
    }

    private static void ordinaryAndFailedAdmission(GameTestHelper test, ServerLevel level, Body nativeBolt, Body ammo) {
        var anchor = nativeBolt.site.anchor();
        var ordinary = anchor.above(3);
        level.setBlockAndUpdate(ordinary, nativeBolt.site.body());
        var ordinaryCrate = (Rac1CrateBlockEntity) level.getBlockEntity(ordinary);
        ordinaryCrate.initializeReward();
        test.assertTrue(Rac1CrateRewards.destroy(level, ordinary, nativeBolt.site.body(), null)
                && rewardCount(level, ordinaryCrate.rewardId()) == 1, "Ordinary crate reward changed");

        var fall = new Body(new Key(1, 1_002),
                new Site(anchor.above(6), nativeBolt.site.body(), List.of(BlockPos.ZERO), Policy.CRATE));
        place(test, level, fall);
        UUID fallingId = inspect(level, fall.key).incarnation();
        level.removeBlock(fall.site.anchor().below(), false);
        fall.site.body().tick(level, fall.site.anchor(), level.random);
        var falling = level.getEntitiesOfClass(FallingBlockEntity.class, new AABB(fall.site.anchor()).inflate(2));
        test.assertTrue(falling.size() == 1 && inspect(level, fall.key).phase() == Phase.LOST
                && rewardCount(level, fallingId) == 0, "Falling was treated as destruction");
        test.assertTrue(Rac1CrateRewards.destroy(level, falling.getFirst(), null)
                && rewardCount(level, fallingId) == 0, "A displaced authored carrier produced a reward");

        var veto = new Body(new Key(1, 1_003),
                new Site(anchor.above(10), ammo.site.body(), List.of(BlockPos.ZERO), Policy.CRATE));
        place(test, level, veto);
        UUID vetoId = inspect(level, veto.key).incarnation();
        int[] attempts = {0};
        Consumer<EntityJoinLevelEvent> cancel = event -> {
            if (event.getLevel() == level && event.getEntity() instanceof ItemEntity item
                    && Rac1CrateAmmoDrop.isMarked(item)) {
                attempts[0]++;
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, cancel);
        try {
            test.assertTrue(breakCrate(level, veto) && !breakCrate(level, veto)
                    && attempts[0] == 1 && rewardCount(level, vetoId) == 1,
                    "Ammo spawn veto rerolled the accepted break");
        } finally {
            NeoForge.EVENT_BUS.unregister(cancel);
        }
    }

    private static void checkRestart(GameTestHelper test, ServerLevel original, ServerLevel nativeWorld,
                                     Body bolt, Body ammo, Body wall, Body nativeBolt, Body nativeWall) {
        for (var body : List.of(bolt, ammo, wall)) {
            test.assertTrue(inspect(original, body.key).phase() == Phase.BROKEN
                    && !install(original, body.key, body.site), "Replay recreated a consumed body after restart");
        }
        var boltId = inspect(original, bolt.key).incarnation();
        test.assertTrue(original.getBlockState(bolt.site.anchor()).is(Blocks.GLASS)
                && !restockFixture(original, bolt.key, boltId) && rewardCount(original, boltId) == 1,
                "Restart lost the fixture tombstone, edit or reward");
        test.assertTrue(original.getBlockState(ammo.site.anchor()).isAir()
                && original.getBlockState(wall.site.anchor()).isAir(), "Late observer found stale native bodies");
        for (var body : List.of(nativeBolt, nativeWall)) {
            test.assertTrue(inspect(nativeWorld, body.key).phase() == Phase.PRESENT
                    && nativeWorld.getBlockState(body.site.anchor()) == body.site.body(),
                    "Reload lost separate native instance or its ownership marker");
        }
        observe(test, original, wall.site.anchor(), Blocks.AIR.defaultBlockState(), false);
        observe(test, nativeWorld, nativeBolt.site.anchor(), nativeBolt.site.body(), true);
        var to = Vec3.atCenterOf(nativeWall.site.anchor());
        test.assertTrue(strike(nativeWorld, nativeWall, inspect(nativeWorld, nativeWall.key).incarnation(),
                IMPACT, to.add(0, 1.5, 0), to), "Reloaded native wall did not accept a real impact");
        System.out.println("Authored-object restart: native markers, independent scopes, wall collision and replay passed");
        test.succeed();
    }

    private static void observe(GameTestHelper test, ServerLevel level, BlockPos pos, BlockState expected,
                                boolean expectedEntity) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        var snapshot = new ClientboundLevelChunkPacketData(chunk);
        var buffer = snapshot.getReadBuffer();
        try {
            var section = new LevelChunkSection(level.registryAccess().registryOrThrow(Registries.BIOME));
            for (int i = 0; i <= chunk.getSectionIndex(pos.getY()); i++) section.read(buffer);
            test.assertTrue(section.getBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15) == expected,
                    "Late-tracking native chunk encoded a stale body at " + pos);
        } finally {
            buffer.release();
        }
        boolean[] sawEntity = {false};
        snapshot.getBlockEntitiesTagsConsumer(chunk.getPos().x, chunk.getPos().z).accept((at, type, tag) -> {
            if (!at.equals(pos)) return;
            sawEntity[0] = true;
            test.assertTrue(tag == null || !tag.contains(Rac1CrateBlockEntity.AUTHORED_KEY_TAG),
                    "Client snapshot exposed the server-only authored key");
        });
        test.assertTrue(sawEntity[0] == expectedEntity, "Late-tracking block entity disagrees with body at " + pos);
    }
}
