package com.github.giannigr.racmc.novalis.terrain;

import com.mojang.authlib.GameProfile;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("racmc_novalis_test")
@PrefixGameTestTemplate(false)
public final class NovalisTerrainGameTests {
    private static final ResourceKey<Level> TERRAIN = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath("racmc_novalis_test", "terrain"));
    private static final Vec3 LANDING = new Vec3(0.5, 65, 0.5);
    private static final Vec3 PAD = new Vec3(-2.167755, NovalisExteriorPadBlock.TOP, -1.689861);
    private static final Vec3 RETURN = new Vec3(2, 65, 2);
    private static final BlockPos REMOVED_FLOOR = BlockPos.containing(LANDING).below();
    private static final BlockPos PLAYER_BLOCK = BlockPos.containing(LANDING).east(2);
    private static final double EPSILON = 1.0E-6;

    private NovalisTerrainGameTests() {}

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void nativeTerrainAndRestart(GameTestHelper test) {
        var server = test.getLevel().getServer();
        ServerLevel level = server.getLevel(TERRAIN);
        test.assertTrue(server instanceof GameTestServer && level != null
                && level.getChunkSource().getGenerator() instanceof NovalisTerrainGenerator,
                "The private dimension did not load the production terrain codec");
        var steve = player(level, "Steve", Pose.STANDING);
        var alex = player(level, "Alex", Pose.CROUCHING);

        var landingBody = steve.getDimensions(Pose.STANDING).makeBoundingBox(LANDING);
        var required = NovalisTerrainSupport.requiredChunks(landingBody);
        test.assertTrue(required.size() == 4, "Landing should exercise the four-chunk collision halo");
        test.assertTrue(required.stream().noneMatch(pos -> level.getChunkSource().getChunkNow(pos.x, pos.z) != null),
                "The candidate chunks should begin unloaded");
        test.assertFalse(NovalisTerrainSupport.hasSafeSupport(level, steve, landingBody), "Unloaded landing accepted");
        test.assertTrue(required.stream().noneMatch(pos -> level.getChunkSource().getChunkNow(pos.x, pos.z) != null),
                "Checking unloaded support must not load it");
        // Only this fixture provisions chunks; the support API above is strictly loaded-only.
        for (var pos : required) {
            level.getChunk(pos.x, pos.z);
        }

        var padBody = alex.getDimensions(Pose.CROUCHING).makeBoundingBox(PAD);
        test.assertTrue(NovalisTerrainSupport.hasSafeSupport(level, alex, padBody), "Native pad cap lacks dry support");
        test.assertTrue(NovalisTerrainSupport.hasSafeSupport(level, steve, steve.getDimensions(Pose.STANDING).makeBoundingBox(PAD)),
                "The exact Gold return pose lacks standing clearance");
        test.assertTrue(NovalisTerrainSupport.hasSafeSupport(level, steve, steve.getDimensions(Pose.STANDING).makeBoundingBox(RETURN)),
                "The separate Overworld return stance lacks standing support");
        for (int x = 1; x <= 2; x++) {
            for (int z = 1; z <= 2; z++) {
                test.assertTrue(level.getBlockState(new BlockPos(x, 64, z)).is(Blocks.CHISELED_STONE_BRICKS),
                        "A departure marker block is missing");
            }
        }
        test.assertTrue(!landingBody.intersects(steve.getDimensions(Pose.STANDING).makeBoundingBox(RETURN))
                && !padBody.intersects(steve.getDimensions(Pose.STANDING).makeBoundingBox(RETURN)),
                "Travel endpoint bodies must be separate");
        for (var mode : new ClipContext.Block[]{ClipContext.Block.COLLIDER, ClipContext.Block.OUTLINE,
                ClipContext.Block.VISUAL}) {
            var hit = level.clip(new ClipContext(PAD.add(0, 1, 0), PAD.add(0, -0.5, 0),
                    mode, ClipContext.Fluid.NONE, alex));
            test.assertTrue(NovalisExteriorPadBlock.matches(hit.getBlockPos(), level.getBlockState(hit.getBlockPos()))
                    && close(hit.getLocation().y, PAD.y), "Pad disagrees with " + mode + " ray " + hit.getLocation());
        }

        if ("read".equals(System.getProperty("racmc.novalisTerrainTestStage"))) {
            test.assertTrue(level.getBlockState(REMOVED_FLOOR).isAir(), "Removed terrain was regenerated after restart");
            test.assertTrue(level.getBlockState(PLAYER_BLOCK).is(Blocks.GLASS), "Player block was overwritten");
            test.assertFalse(NovalisTerrainSupport.hasSafeSupport(level, steve, landingBody),
                    "Readiness accepted the edited landing");
            test.succeed();
            return;
        }

        test.assertTrue(NovalisTerrainSupport.hasSafeSupport(level, steve, landingBody), "Landing is obstructed");
        for (Player body : new Player[]{steve, alex}) {
            place(body, LANDING);
            Vec3 step = PAD.subtract(LANDING).multiply(0.125, 0, 0.125);
            for (int i = 0; i < 8; i++) {
                body.move(MoverType.SELF, step.add(0, -0.0625, 0));
                test.assertTrue(body.onGround(), body.getScoreboardName() + " fell crossing the landing seam");
            }
            test.assertTrue(body.position().distanceToSqr(PAD) < EPSILON,
                    body.getScoreboardName() + " could not step onto the cap: " + body.position());
        }

        place(steve, new Vec3(4.5, 65, 4.5));
        steve.move(MoverType.SELF, new Vec3(0, -0.0625, 1));
        test.assertTrue(close(steve.getY(), 65.5), "The raised berth's first half-step is missing");
        steve.move(MoverType.SELF, new Vec3(0, -0.0625, 1));
        test.assertTrue(close(steve.getY(), 66), "The raised berth's second half-step is missing");
        steve.move(MoverType.SELF, new Vec3(0, 0.42, 0.2));
        test.assertTrue(steve.getY() > 66.4 && !steve.onGround(), "Cannot rise into jump clearance");
        steve.move(MoverType.SELF, new Vec3(0, -1, 0));
        test.assertTrue(close(steve.getY(), 66) && steve.onGround(), "Fall does not land on the berth");

        var wet = new Vec3(9.5, 64.5, 3.5);
        place(steve, wet.add(-2, 0.5, 0));
        steve.move(MoverType.SELF, new Vec3(2, 0, 0));
        steve.move(MoverType.SELF, new Vec3(0, -1, 0));
        test.assertTrue(steve.position().distanceToSqr(wet) < EPSILON && steve.onGround()
                && level.getFluidState(BlockPos.containing(wet)).is(FluidTags.WATER),
                "The shallows should allow a fall to a wet bed");
        test.assertFalse(NovalisTerrainSupport.hasSafeSupport(level, steve, steve.getBoundingBox()),
                "A wet bed should not admit a travel transfer");

        routes(test, level, steve);
        level.removeBlock(REMOVED_FLOOR, false);
        level.setBlock(PLAYER_BLOCK, Blocks.GLASS.defaultBlockState(), Block.UPDATE_ALL);
        test.assertFalse(NovalisTerrainSupport.hasSafeSupport(level, steve, landingBody),
                "A live edit should invalidate arrival without installing or repairing terrain");
        test.succeed();
    }

    private static void routes(GameTestHelper test, ServerLevel level, Player player) {
        Set<ChunkPos> chunks = new HashSet<>();
        walk(test, level, player, chunks, "Waterworks lower floor", LANDING, new Vec3(5.5, 65, 2.5),
                new Vec3(7.5, 65, 1.5), new Vec3(13.5, 65, 1.5), new Vec3(14.5, 65, 3.5),
                new Vec3(20, 65.5, 6), new Vec3(25, 66.5, 7.5), new Vec3(35, 69.5, 10.5), new Vec3(44.5, 70, 8.5));
        walk(test, level, player, chunks, "Waterworks upper galleries", new Vec3(35, 69.5, 10.5),
                new Vec3(34, 72.5, 19.5), new Vec3(44, 76, 20.5), new Vec3(46, 77, 12.5),
                new Vec3(62, 81, 9.5), new Vec3(70, 82, -4.5), new Vec3(77, 84, -12.5),
                new Vec3(86, 85, -9.5), new Vec3(89, 87.5, -17.5), new Vec3(94, 91, -31.5),
                new Vec3(81, 91.5, -26.5), new Vec3(72, 91.5, -32.5), new Vec3(67, 91.5, -38.5));
        walk(test, level, player, chunks, "Tobruk bypass and bridge", new Vec3(5, 65, -2.5),
                new Vec3(7, 65, -6.5), new Vec3(19, 61.5, -7.5), new Vec3(20, 58, -19.5),
                new Vec3(18, 54.5, -29.5), new Vec3(13, 52.5, -22.5), new Vec3(6, 50, -16.5),
                new Vec3(7, 50, -22.5), new Vec3(9, 50.5, -27.5), new Vec3(9, 50.5, -31.5),
                new Vec3(6, 50, -36.5), new Vec3(2, 50, -45.5), new Vec3(-2, 50, -53.5));
        walk(test, level, player, chunks, "Crater ridge approach", new Vec3(-2, 50, -53.5),
                new Vec3(4, 50, -66.5), new Vec3(18, 50, -82.5), new Vec3(32, 52, -115.5),
                new Vec3(32, 55, -123.5), new Vec3(39, 57, -130.5), new Vec3(34, 60.5, -138.5));
        walk(test, level, player, chunks, "Mushroom Cave dry entry", new Vec3(4, 66, 9),
                new Vec3(2, 66, 15), new Vec3(2, 66, 21));
        walk(test, level, player, chunks, "Mushroom Cave far chamber", new Vec3(-41, 66, 32.5),
                new Vec3(-45, 65, 30.5), new Vec3(-44.5, 63.5, 25.5),
                new Vec3(-39, 63, 23.5), new Vec3(-35, 63, 26.5));
        walk(test, level, player, chunks, "Crater river recovery bank", new Vec3(-68.25, 49.5, -75.5),
                new Vec3(-71.5, 51, -81.5), new Vec3(-78, 54, -84), new Vec3(-87, 54, -84.5));
        walk(test, level, player, chunks, "Western underpass", new Vec3(-3, 65, 1.5),
                new Vec3(-7, 64, 2.5), new Vec3(-11, 62.5, 4.5), new Vec3(-15, 62.5, 6.5));
        player.setPose(Pose.SWIMMING);
        player.refreshDimensions();
        swim(test, level, player, chunks, "Mushroom Cave submerged pipe", new Vec3(2, 64, 26.5),
                new Vec3(2, 64, 31.5), new Vec3(-7, 64, 37.5), new Vec3(-24, 64, 35.5),
                new Vec3(-36, 64, 33.1));
        swim(test, level, player, chunks, "Crater river", new Vec3(4, 47.5, -31.5),
                new Vec3(-18, 47.5, -39.5), new Vec3(-46, 47.5, -66.5), new Vec3(-65, 47.5, -74.5));
        test.getLevel().getServer().sendSystemMessage(Component.literal(
                "Novalis native route fixture evaluated " + chunks.size() + " loaded terrain chunks"));
    }

    private static void walk(GameTestHelper test, ServerLevel level, Player player, Set<ChunkPos> loaded,
                             String route, Vec3... points) {
        load(test, level, player, loaded, points[0]);
        place(player, points[0]);
        for (int i = 1; i < points.length; i++) {
            Vec3 from = points[i - 1];
            Vec3 to = points[i];
            int steps = (int) Math.ceil(to.subtract(from).horizontalDistance() * 4);
            for (int j = 1; j <= steps; j++) {
                Vec3 probe = from.lerp(to, (double) j / steps);
                load(test, level, player, loaded, probe);
                player.move(MoverType.SELF, new Vec3(probe.x - player.getX(), -0.5, probe.z - player.getZ()));
                test.assertTrue(Math.abs(probe.x - player.getX()) < EPSILON
                                && Math.abs(probe.z - player.getZ()) < EPSILON && Math.abs(probe.y - player.getY()) < 0.85,
                        route + " blocked or unsupported at " + probe + ": " + player.position());
            }
        }
    }

    private static void swim(GameTestHelper test, ServerLevel level, Player player, Set<ChunkPos> loaded,
                             String route, Vec3... points) {
        load(test, level, player, loaded, points[0]);
        player.setPos(points[0]);
        for (int i = 1; i < points.length; i++) {
            Vec3 from = points[i - 1];
            Vec3 to = points[i];
            int steps = (int) Math.ceil(to.subtract(from).horizontalDistance() * 4);
            for (int j = 1; j <= steps; j++) {
                Vec3 probe = from.lerp(to, (double) j / steps);
                load(test, level, player, loaded, probe);
                player.move(MoverType.SELF, probe.subtract(player.position()));
                test.assertTrue(player.position().distanceToSqr(probe) < EPSILON
                                && level.getFluidState(BlockPos.containing(probe)).is(FluidTags.WATER),
                        route + " lacks a swimmable opening at " + probe);
            }
        }
    }

    private static void load(GameTestHelper test, ServerLevel level, Player player, Set<ChunkPos> loaded, Vec3 feet) {
        var body = player.getDimensions(player.getPose()).makeBoundingBox(feet);
        for (ChunkPos pos : NovalisTerrainSupport.requiredChunks(body)) {
            if (loaded.add(pos)) {
                test.assertTrue(loaded.size() <= 120, "Private route fixture exceeded the chunk budget");
                level.getChunk(pos.x, pos.z);
            }
        }
    }

    private static Player player(ServerLevel level, String name, Pose pose) {
        var player = new Player(level, BlockPos.ZERO, 0, new GameProfile(UUID.randomUUID(), name)) {
            @Override public boolean isCreative() { return false; }
            @Override public boolean isSpectator() { return false; }
        };
        player.setPose(pose);
        player.refreshDimensions();
        player.setShiftKeyDown(pose == Pose.CROUCHING);
        return player;
    }

    private static void place(Player player, Vec3 point) {
        player.setPos(point);
        player.setOnGround(true);
    }

    private static boolean close(double actual, double expected) {
        return Math.abs(actual - expected) < EPSILON;
    }
}
