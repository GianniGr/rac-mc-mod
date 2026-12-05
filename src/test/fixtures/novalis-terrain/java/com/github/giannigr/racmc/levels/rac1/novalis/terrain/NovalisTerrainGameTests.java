package com.github.giannigr.racmc.levels.rac1.novalis.terrain;

import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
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
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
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
    private static final BlockPos HUB_FLOOR = new BlockPos(-1, 64, 0);
    private static final BlockPos NEW_HYDRO_LEDGE = new BlockPos(-95, 54, 15);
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
            boolean legacy = Boolean.getBoolean("racmc.novalisTerrainExpectLegacy");
            var oldFloor = level.getBlockState(HUB_FLOOR);
            test.assertTrue(legacy ? oldFloor.is(Blocks.SMOOTH_SANDSTONE)
                            : oldFloor.getBlock() instanceof NovalisTerrainBlock,
                    "Restart changed a generated hub cell's terrain profile");
            test.assertTrue(level.getBlockState(NEW_HYDRO_LEDGE).getBlock() instanceof NovalisTerrainBlock,
                    "An unexplored Hydro-Pack chunk did not use the fitted terrain");
            test.succeed();
            return;
        }

        test.assertTrue(NovalisTerrainSupport.hasSafeSupport(level, steve, landingBody), "Landing is obstructed");
        test.assertTrue(NovalisTerrainBlock.hasRetailSurface(level.getBlockState(HUB_FLOOR)),
                "The surveyed hub should have a native support and a missing-art fallback");
        var fullFloor = level.getBlockState(HUB_FLOOR);
        var nativeFloor = (NovalisTerrainBlock) fullFloor.getBlock();
        test.assertFalse(nativeFloor.canPlaceLiquid(steve, level, HUB_FLOOR, fullFloor, Fluids.WATER)
                        || nativeFloor.placeLiquid(level, HUB_FLOOR, fullFloor, Fluids.WATER.defaultFluidState()),
                "A full terrain cell should contain water without becoming waterlogged");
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
        var failures = new ArrayList<String>();
        walkBothWays(test, level, player, chunks, failures, "Waterworks lower floor", LANDING, new Vec3(5.5, 65, 1.5),
                new Vec3(7.5, 65, 1.5), new Vec3(13.5, 65, 1.5), new Vec3(14.5, 65, 3.5),
                new Vec3(20, 65.5, 6), new Vec3(26, 66.75, 7.5), new Vec3(33, 68.5, 7.5),
                new Vec3(35, 69.75, 8.5), new Vec3(36.5, 70.25, 9.5));
        walkBothWays(test, level, player, chunks, failures, "Waterworks middle gallery", new Vec3(45.5, 76.5, 12.5),
                new Vec3(49, 77.5, 12), new Vec3(54, 79, 12), new Vec3(57, 80, 10), new Vec3(62, 81.25, 9),
                new Vec3(68.5, 81.25, 6.5), new Vec3(68, 81.25, 0), new Vec3(68.5, 81.25, -5.5));
        walkBothWays(test, level, player, chunks, failures, "Waterworks reservoir west banks",
                new Vec3(72.5, 83.5, -5.5), new Vec3(73.5, 83.75, -6.5), new Vec3(74.5, 84.125, -8.5),
                new Vec3(74.5, 84.125, -11.5), new Vec3(75.5, 84.125, -11.5), new Vec3(76.5, 84.125, -12.5),
                new Vec3(81, 84.125, -12.5), new Vec3(83.5, 84.125, -10.5),
                new Vec3(85.5, 84.25, -8.5));
        walkBothWays(test, level, player, chunks, failures, true, "Waterworks reservoir east banks",
                new Vec3(88.5, 86.25, -8.5), new Vec3(94, 86, -12), new Vec3(97.5, 85.5, -12),
                new Vec3(100, 84.25, -16),
                new Vec3(102, 84.25, -25), new Vec3(96, 84.25, -34), new Vec3(91.5, 84.25, -33.5));
        walkBothWays(test, level, player, chunks, failures, "Worker hall", new Vec3(94.5, 90.75, -28.5),
                new Vec3(88, 91.25, -26), new Vec3(81, 91.5, -26.5), new Vec3(73, 91.5, -32.5),
                new Vec3(67, 91.75, -38));
        walkBothWays(test, level, player, chunks, failures, "Crater landing and upper lip", LANDING,
                new Vec3(0.5, 65, -4.5));
        walkBothWays(test, level, player, chunks, failures, "Crater lower lip and north shore",
                new Vec3(9.5, 50.25, -14.5), new Vec3(7.5, 49.75, -19.5), new Vec3(7.5, 49.25, -22.5));
        walkBothWays(test, level, player, chunks, failures, "Crater mission terrace", new Vec3(5, 50, -39),
                new Vec3(12, 50, -45), new Vec3(21, 50, -52), new Vec3(28, 50, -52));
        walkBothWays(test, level, player, chunks, failures, true, "Crater ridge approach", new Vec3(1, 50, -53.5),
                new Vec3(4, 50, -66.5), new Vec3(18, 50, -82.5), new Vec3(32, 52, -115.5),
                new Vec3(32, 55, -123.5), new Vec3(40, 57, -130), new Vec3(40, 58.5, -135), new Vec3(34, 60.5, -138.5));
        walkBothWays(test, level, player, chunks, failures, "Mushroom Cave entry", new Vec3(3.5, 66, 10.5),
                new Vec3(2, 65.75, 15), new Vec3(2, 65.75, 18.5));
        walkBothWays(test, level, player, chunks, failures, "Mushroom Cave far chamber", new Vec3(-43.5, 62.75, 30.5),
                new Vec3(-44.5, 62.75, 25.5), new Vec3(-49, 62.75, 25.5), new Vec3(-53.5, 63, 27.5));
        walkBothWays(test, level, player, chunks, failures, true, "Tobruk recovery bank",
                new Vec3(-70.5, 50.25, -81.5), new Vec3(-73, 51, -81), new Vec3(-78, 53, -84),
                new Vec3(-87, 54.25, -85));
        walkBothWays(test, level, player, chunks, failures, true, "Hydro-Pack bank and cavern",
                new Vec3(-83.5, 51, -4.5), new Vec3(-88, 53.25, -7), new Vec3(-88, 54, 2),
                new Vec3(-92, 54.75, 9), new Vec3(-94, 55, 15));
        walkBothWays(test, level, player, chunks, failures, "Western underpass", new Vec3(-4, 65, 2),
                new Vec3(-8, 64.25, 3.75), new Vec3(-13, 62.75, 5), new Vec3(-16, 62.75, 7));
        verify(failures, () -> enterMushroomPool(test, level, player, chunks));
        player.setPose(Pose.SWIMMING);
        player.refreshDimensions();
        verify(failures, () -> swim(test, level, player, chunks, "Upper Waterworks reservoir",
                new Vec3(86, 80.5, -17), new Vec3(90, 80.5, -23), new Vec3(89.5, 80.5, -27)));
        verify(failures, () -> swim(test, level, player, chunks, "Mushroom Cave submerged pipe", new Vec3(0, 64, 27),
                new Vec3(4, 64, 35), new Vec3(-7, 64, 40), new Vec3(-16, 62.75, 39),
                new Vec3(-27, 62.5, 37), new Vec3(-39, 62.5, 33)));
        verify(failures, () -> swim(test, level, player, chunks, "Crater river to Hydro-Pack bank", new Vec3(8, 47.5, -28),
                new Vec3(0, 47.5, -26), new Vec3(-23, 47.5, -17), new Vec3(-46, 47.5, -7),
                new Vec3(-72, 47.5, 0), new Vec3(-74, 47.5, -0.75)));
        verify(failures, () -> swim(test, level, player, chunks, "Crater river southern fork", new Vec3(1, 47.5, -31.5),
                new Vec3(-17, 47.5, -40), new Vec3(-40, 47.5, -54), new Vec3(-54, 47.5, -56),
                new Vec3(-60, 47.5, -58.5), new Vec3(-62, 47.5, -66), new Vec3(-60, 47.5, -74),
                new Vec3(-62.25, 47.5, -75.5)));
        verify(failures, () -> mushroomBank(test, level, player, chunks));
        verify(failures, () -> docks(test, level, player, chunks));
        verify(failures, () -> liveFitLandmarks(test, level, player, chunks));
        verify(failures, () -> clearanceAndRays(test, level, player, chunks));
        test.getLevel().getServer().sendSystemMessage(Component.literal(
                "Novalis native route fixture evaluated " + chunks.size() + " loaded terrain chunks"));
        failures.forEach(failure -> level.getServer().sendSystemMessage(Component.literal(failure)));
        test.assertTrue(failures.isEmpty(), failures.size() + " terrain probes failed");
    }

    private static void liveFitLandmarks(GameTestHelper test, ServerLevel level, Player player, Set<ChunkPos> chunks) {
        // Fixed leads from the composed trial, plus the neighboring opaque art contacts
        // measured in place on both media revisions. This fixture uses no disc.
        Vec3 caveEye = new Vec3(9.00302, 68.80988 + 1.62, 29.72729);
        Vec3 caveLook = Vec3.directionFromRotation(31.2f, 75.29f);
        for (Vec3 point : new Vec3[]{
                new Vec3(74.72, 84.125, -10.02), new Vec3(89.5, 84.125, -21.5),
                new Vec3(59.5, 85.625, 24.5), new Vec3(5.5, 65.75, 15.5),
                new Vec3(9.5, 61.25, 29.5), new Vec3(2, 67.37, 15),
                new Vec3(77.5, 84, -10.5), new Vec3(54.5, 81.5, 18.5),
                new Vec3(26.5, 59, -21.5), caveEye, caveEye.add(caveLook.scale(20))}) {
            load(test, level, player, chunks, point);
        }
        for (var mode : new ClipContext.Block[]{ClipContext.Block.COLLIDER, ClipContext.Block.OUTLINE,
                ClipContext.Block.VISUAL}) {
            ray(test, level, player, mode, new Vec3(74.72, 85, -10.02), new Vec3(74.72, 83, -10.02), 84.125);
            ray(test, level, player, mode, new Vec3(89.5, 85, -21.5), new Vec3(89.5, 83, -21.5), 84.125);
            ray(test, level, player, mode, new Vec3(59.5, 86.5, 24.5), new Vec3(59.5, 85, 24.5), 85.625);
            ray(test, level, player, mode, new Vec3(5.5, 66.5, 15.5), new Vec3(5.5, 65, 15.5), 65.75);
            ray(test, level, player, mode, new Vec3(9.5, 67, 29.5), new Vec3(9.5, 60, 29.5), 61.25);
            openRay(test, level, player, mode, new Vec3(77.5, 85.5, -10.5), new Vec3(77.5, 83.5, -10.5));
            openRay(test, level, player, mode, new Vec3(54.5, 82.5, 18.5), new Vec3(54.5, 80.5, 18.5));
            openRay(test, level, player, mode, new Vec3(26.5, 60, -21.5), new Vec3(26.5, 58, -21.5));
            openRay(test, level, player, mode, new Vec3(2, 67.37, 15), new Vec3(-2, 67.37, 15));
            openRay(test, level, player, mode, new Vec3(2, 67.37, 15), new Vec3(2, 72.5, 15));
            openRay(test, level, player, mode, caveEye, caveEye.add(caveLook.scale(16)));
        }
        test.assertTrue(level.getFluidState(new BlockPos(89, 81, -22)).is(FluidTags.WATER),
                "The fitted reservoir shelf must keep native water below it");
    }

    private static void openRay(GameTestHelper test, ServerLevel level, Player player, ClipContext.Block mode,
                                Vec3 from, Vec3 to) {
        var hit = level.clip(new ClipContext(from, to, mode, ClipContext.Fluid.NONE, player));
        test.assertTrue(hit.getType() == HitResult.Type.MISS, mode + " ray " + from + " hit unsupported geometry "
                + hit.getLocation());
    }

    private static void enterMushroomPool(GameTestHelper test, ServerLevel level, Player player, Set<ChunkPos> chunks) {
        var ledge = new Vec3(2, 65.75, 18.5);
        load(test, level, player, chunks, ledge);
        place(player, ledge);
        for (int i = 1; i <= 12; i++) {
            var probe = ledge.add(0, -0.02 * i, 0.25 * i);
            load(test, level, player, chunks, probe);
            player.move(MoverType.SELF, probe.subtract(player.position()));
            test.assertTrue(sameColumn(player.position(), probe),
                    "Mushroom Cave dry entry does not open onto its pool at " + probe);
        }
        player.setPose(Pose.SWIMMING);
        player.refreshDimensions();
        player.move(MoverType.SELF, new Vec3(0, -1.5, 0.25));
        test.assertTrue(player.getY() < 65 && level.getFluidState(player.blockPosition()).is(FluidTags.WATER),
                "Mushroom Cave approach could not descend into the near pool");
    }

    private static void mushroomBank(GameTestHelper test, ServerLevel level, Player player, Set<ChunkPos> chunks) {
        var wet = new Vec3(-39, 62.5, 33);
        var bank = new Vec3(-44.5, 63.25, 30.5);
        load(test, level, player, chunks, wet);
        player.setPos(wet);
        for (int i = 1; i <= 24; i++) {
            Vec3 horizontal = wet.lerp(bank, i / 24.0);
            double y = wet.y + (bank.y - wet.y) * Math.min(1, i / 10.0);
            Vec3 probe = new Vec3(horizontal.x, y, horizontal.z);
            load(test, level, player, chunks, probe);
            player.move(MoverType.SELF, probe.subtract(player.position()));
            test.assertTrue(player.position().distanceToSqr(probe) < EPSILON,
                    "Mushroom Cave swim-to-bank seam blocked at " + probe + ": " + player.position());
        }
        player.setPose(Pose.STANDING);
        player.refreshDimensions();
        player.move(MoverType.SELF, new Vec3(0, -0.75, 0));
        test.assertTrue(NovalisTerrainSupport.hasSafeSupport(level, player, player.getBoundingBox()),
                "Mushroom Cave swim-to-bank seam did not reach dry standing support");
    }

    private static void docks(GameTestHelper test, ServerLevel level, Player player, Set<ChunkPos> chunks) {
        player.setPose(Pose.STANDING);
        player.refreshDimensions();
        for (Vec3 dock : new Vec3[]{
                new Vec3(-0.125, 65, -4.5), new Vec3(9.5, 50.25, -14.5), new Vec3(9.5, 50.25, -18.5),
                new Vec3(36.5, 70.25, 9.5), new Vec3(38.5, 73.25, 12.5),
                new Vec3(39.5, 73.25, 12.5), new Vec3(42.5, 76.5, 14.5),
                new Vec3(68.5, 81.25, -5.5), new Vec3(72.5, 83.5, -5.5),
                new Vec3(85.5, 84.25, -8.5), new Vec3(88.5, 86.25, -8.5),
                new Vec3(91.5, 84.25, -33.5), new Vec3(93.5, 87.75, -31.5),
                new Vec3(94.5, 90.75, -28.5), new Vec3(94.5, 84.5, -18.5), new Vec3(94.5, 86.25, -15.5)}) {
            load(test, level, player, chunks, dock);
            test.assertTrue(NovalisTerrainSupport.hasSafeSupport(level, player, player.getDimensions(Pose.STANDING)
                    .makeBoundingBox(dock)), "Lift bank lacks clearance or support at " + dock);
        }
    }

    private static void clearanceAndRays(GameTestHelper test, ServerLevel level, Player player, Set<ChunkPos> chunks) {
        var upper = new Vec3(-0.125, 65, -6.75);
        var crown = new Vec3(0.125, 65.125, -9);
        var firstQuarter = new Vec3(0.875, 63.25, -11.25);
        var middle = new Vec3(2.75, 58.75, -13.875);
        var thirdQuarter = new Vec3(5.625, 54.5, -15.75);
        var lower = new Vec3(9.5, 50.75, -16.875);
        deckClearance(test, level, player, chunks, upper, crown);
        deckClearance(test, level, player, chunks, crown, firstQuarter);
        deckClearance(test, level, player, chunks, firstQuarter, middle);
        deckClearance(test, level, player, chunks, middle, thirdQuarter);
        deckClearance(test, level, player, chunks, thirdQuarter, lower);
        for (AABB shaft : new AABB[]{
                new AABB(35.25, 70, 10.5, 37.875, 75.05, 13.125),
                new AABB(40.4375, 73, 10.9375, 43.0625, 78.425, 13.5625),
                new AABB(69.8125, 81.625, -5.625, 71.1875, 85.175, -4.25),
                new AABB(86.125, 84.625, -9.375, 87.5, 88.175, -8),
                new AABB(91, 84.625, -32.25, 92.375, 89.675, -30.875),
                new AABB(93.4375, 87.625, -30.5, 94.8125, 92.675, -29.125),
                new AABB(93.6875, 84.625, -17.5, 95.0625, 88.175, -16.125)}) {
            load(test, level, player, chunks, shaft.getCenter());
            test.assertTrue(level.noBlockCollision(player, shaft), "A Waterworks lift column is obstructed: " + shaft);
        }
        for (ClipContext.Block mode : new ClipContext.Block[]{ClipContext.Block.COLLIDER,
                ClipContext.Block.OUTLINE, ClipContext.Block.VISUAL}) {
            ray(test, level, player, mode, new Vec3(-12.5, 64, 5.5), new Vec3(-12.5, 70, 5.5), 67.5);
            ray(test, level, player, mode, new Vec3(9.5, 66, 3.5), new Vec3(9.5, 64, 3.5), 64.5);
            ray(test, level, player, mode, new Vec3(-60.5, 49, -58.5), new Vec3(-60.5, 56, -58.5), 54);
            var wall = level.clip(new ClipContext(new Vec3(-4.5, 64.5, 37.5), new Vec3(-9.5, 64.5, 37.5),
                    mode, ClipContext.Fluid.NONE, player));
            test.assertTrue(wall.getType() == HitResult.Type.BLOCK && wall.getLocation().x >= -5.001,
                    "The cave's straight shortcut did not hit the wall");
            var gap = level.clip(new ClipContext(new Vec3(9.5, 54, -28.5), new Vec3(9.5, 49, -28.5),
                    mode, ClipContext.Fluid.NONE, player));
            test.assertTrue(gap.getType() == HitResult.Type.MISS, "The hinged bridge gap has a hidden flat floor");
            var workGap = level.clip(new ClipContext(new Vec3(49.5, 73, 6), new Vec3(49.5, 65, 6),
                    mode, ClipContext.Fluid.NONE, player));
            test.assertTrue(workGap.getType() == HitResult.Type.MISS, "The Waterworks lower gap has a blanket floor");
        }
        var voidCell = new BlockPos(73, 64, -239);
        test.assertTrue(level.getBlockState(voidCell).isAir() && level.getBlockState(voidCell.below()).isAir(),
                "Backdrop acquired a blanket support");
    }

    private static void deckClearance(GameTestHelper test, ServerLevel level, Player player, Set<ChunkPos> chunks,
                                      Vec3 start, Vec3 end) {
        for (int i = 0; i <= 16; i++) {
            Vec3 deck = start.lerp(end, i / 16.0);
            load(test, level, player, chunks, deck);
            var volume = new AABB(deck.x - 1.375, deck.y - .375, deck.z - 1.375,
                    deck.x + 1.375, deck.y + 1.8, deck.z + 1.375);
            test.assertTrue(level.noBlockCollision(player, volume), "Crater lift blocked near " + deck);
        }
    }

    private static void ray(GameTestHelper test, ServerLevel level, Player player, ClipContext.Block mode,
                            Vec3 from, Vec3 to, double y) {
        var hit = level.clip(new ClipContext(from, to, mode, ClipContext.Fluid.NONE, player));
        test.assertTrue(hit.getType() == HitResult.Type.BLOCK && close(hit.getLocation().y, y),
                mode + " ray expected Y" + y + " at " + from + ", hit " + hit.getLocation());
    }

    private static void walkBothWays(GameTestHelper test, ServerLevel level, Player player, Set<ChunkPos> loaded,
                                     List<String> failures, String route, Vec3... points) {
        walkBothWays(test, level, player, loaded, failures, false, route, points);
    }

    private static void walkBothWays(GameTestHelper test, ServerLevel level, Player player, Set<ChunkPos> loaded,
                                     List<String> failures, boolean hop, String route, Vec3... points) {
        verify(failures, () -> walk(test, level, player, loaded, hop, route, points));
        var reverse = new Vec3[points.length];
        for (int i = 0; i < points.length; i++) {
            reverse[i] = points[points.length - 1 - i];
        }
        verify(failures, () -> walk(test, level, player, loaded, hop, route + " (return)", reverse));
    }

    private static void verify(List<String> failures, Runnable check) {
        try {
            check.run();
        } catch (GameTestAssertException failure) {
            failures.add(failure.getMessage());
        }
    }

    private static void walk(GameTestHelper test, ServerLevel level, Player player, Set<ChunkPos> loaded,
                             boolean hop, String route, Vec3... points) {
        load(test, level, player, loaded, points[0]);
        var start = points[0];
        var floor = level.clip(new ClipContext(start.add(0, .7, 0), start.add(0, -.7, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        test.assertTrue(floor.getType() == HitResult.Type.BLOCK, route + " start lacks support: " + start);
        place(player, floor.getLocation());
        int samples = 0;
        int hops = 0;
        for (int i = 1; i < points.length; i++) {
            Vec3 from = points[i - 1];
            Vec3 to = points[i];
            int steps = (int) Math.ceil(to.subtract(from).horizontalDistance() * 4);
            samples += steps;
            for (int j = 1; j <= steps; j++) {
                Vec3 probe = from.lerp(to, (double) j / steps);
                load(test, level, player, loaded, probe);
                player.move(MoverType.SELF, new Vec3(probe.x - player.getX(), -0.08, probe.z - player.getZ()));
                if (hop && !sameColumn(player.position(), probe)) {
                    player.move(MoverType.SELF, new Vec3(0, 0.42, 0));
                    player.move(MoverType.SELF, new Vec3(probe.x - player.getX(), 0.33, probe.z - player.getZ()));
                    hops++;
                }
                player.move(MoverType.SELF, new Vec3(0, -1.125, 0));
                test.assertTrue(sameColumn(player.position(), probe)
                                && Math.abs(probe.y - player.getY()) < 0.95 && player.onGround(),
                        route + " blocked or unsupported at " + probe + ": " + player.position());
            }
        }
        level.getServer().sendSystemMessage(Component.literal(route + ": " + samples + " walk samples, " + hops + " hops"));
    }

    private static boolean sameColumn(Vec3 a, Vec3 b) {
        return Math.abs(a.x - b.x) < EPSILON && Math.abs(a.z - b.z) < EPSILON;
    }

    private static void swim(GameTestHelper test, ServerLevel level, Player player, Set<ChunkPos> loaded,
                             String route, Vec3... points) {
        load(test, level, player, loaded, points[0]);
        player.setPos(points[0]);
        int samples = 0;
        for (int i = 1; i < points.length; i++) {
            Vec3 from = points[i - 1];
            Vec3 to = points[i];
            int steps = (int) Math.ceil(to.subtract(from).horizontalDistance() * 4);
            samples += steps;
            for (int j = 1; j <= steps; j++) {
                Vec3 probe = from.lerp(to, (double) j / steps);
                load(test, level, player, loaded, probe);
                player.move(MoverType.SELF, probe.subtract(player.position()));
                test.assertTrue(player.position().distanceToSqr(probe) < EPSILON
                                && level.getFluidState(BlockPos.containing(probe)).is(FluidTags.WATER),
                        route + " lacks a swimmable opening at " + probe + ": " + player.position()
                                + ", state " + level.getBlockState(BlockPos.containing(probe)));
            }
        }
        level.getServer().sendSystemMessage(Component.literal(route + ": " + samples + " swim samples"));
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
