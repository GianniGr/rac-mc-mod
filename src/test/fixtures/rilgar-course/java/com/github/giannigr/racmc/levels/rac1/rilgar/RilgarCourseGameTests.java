package com.github.giannigr.racmc.levels.rac1.rilgar;

import static com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform.sourceToWorld;

import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse.Pose;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("racmc_rilgar_test")
@PrefixGameTestTemplate(false)
public final class RilgarCourseGameTests {
    private RilgarCourseGameTests() {}

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void productionDimensionAndReadiness(GameTestHelper test) {
        var server = test.getLevel().getServer();
        ServerLevel course = server.getLevel(RilgarRaceCourse.LEVEL);
        test.assertTrue(server instanceof GameTestServer && course != null
                        && course.getChunkSource().getGenerator() instanceof RilgarTrackGenerator,
                "The production Rilgar dimension or generator did not load");

        Pose entry = RilgarRaceCourse.entry();
        var chunks = NovalisTerrainSupport.requiredChunks(body(entry.position()));
        test.assertTrue(chunks.stream().allMatch(pos -> course.getChunkSource().getChunkNow(pos.x, pos.z) == null),
                "The race dimension should begin with the entry unloaded");
        test.assertFalse(RilgarRaceCourse.isReady(course, entry), "Unloaded course entry passed readiness");
        test.assertTrue(chunks.stream().allMatch(pos -> course.getChunkSource().getChunkNow(pos.x, pos.z) == null),
                "A readiness query loaded entry chunks");
        test.assertFalse(RilgarRaceCourse.isReady(test.getLevel(), entry), "Readiness accepted the wrong level key");

        var sites = new ArrayList<>(RilgarRaceCourse.startGrid());
        sites.addAll(RilgarRaceCourse.recoverySpots());
        sites.add(entry);
        sites.add(RilgarRaceCourse.exit());
        for (Pose site : sites) {
            var feet = site.position();
            for (var pos : NovalisTerrainSupport.requiredChunks(body(feet))) {
                course.getChunk(pos.x, pos.z); // only this isolated fixture requests any chunk
            }
            test.assertTrue(RilgarRaceCourse.isReady(course, site), "Unsafe native course pose: " + site);
            var floor = hit(course, feet.add(0, .35, 0), feet.add(0, -.3, 0), ClipContext.Block.COLLIDER);
            test.assertTrue(floor.getType() == HitResult.Type.BLOCK && Math.abs(floor.getLocation().y - feet.y) < 1E-7
                            && course.getBlockState(floor.getBlockPos()).getBlock() instanceof RilgarTrackBlock,
                    "Pose did not touch the actual course block: " + site);
        }

        // A live obstruction may invalidate an otherwise fitted and loaded pose.
        BlockPos head = BlockPos.containing(entry.position()).above();
        course.setBlockAndUpdate(head, Blocks.STONE.defaultBlockState());
        test.assertFalse(RilgarRaceCourse.isReady(course, entry), "Ready pose accepted an obstructed rider");

        assertGround(test, course, "banked northeast ramp", sourceToWorld(294.3, 449.75, 63.92), .19);
        assertGround(test, course, "upper west bridge", sourceToWorld(97.85, 418.15, 76), .13);
        assertGround(test, course, "lower west tunnel", sourceToWorld(97.85, 418.15, 68), .13);
        var gap = sourceToWorld(139.75, 248.5, 76.9);
        course.getChunkAt(BlockPos.containing(gap));
        test.assertTrue(hit(course, gap.add(0, 3, 0), gap.add(0, -2, 0), ClipContext.Block.COLLIDER).getType()
                == HitResult.Type.MISS, "An invisible solid bridged the upper west shortcut gap");
        test.assertTrue(RilgarRaceCourse.isOutOfBounds(sourceToWorld(290, 446, 61.3))
                        && !RilgarRaceCourse.isOutOfBounds(sourceToWorld(288.45, 446.86, 62.48)),
                "Crash plane lost the measured difference between water and the low road");
        System.out.printf("P117 NATIVE COURSE PASS: %d generated ready poses, probes for bank, tunnel and gap%n",
                sites.size());
        verifyCity(test, course);
        test.succeed();
    }

    private static void verifyCity(GameTestHelper test, ServerLevel level) {
        assertDry(test, level, RilgarCity.LANDING);
        assertDry(test, level, RilgarCity.STATION_2_STAND);
        assertDry(test, level, RilgarCity.STATION_4_STAND);
        for (var lip : BlockPos.betweenClosed(44, 82, 59, 47, 82, 60)) {
            if (lip.getZ() == 59 && (lip.getX() == 44 || lip.getX() == 47)) continue;
            test.assertTrue(level.getBlockState(lip).isAir(), "Solid block in the station 4 taxi recess: " + lip);
        }
        assertDry(test, level, RilgarCity.HOST_STAND);
        assertDry(test, level, RilgarCity.HOST_RESULT_STAND);
        assertDry(test, level, new Vec3(13.625, 83, 72.125)); // upper station 3
        assertDry(test, level, new Vec3(116.375, 61, 39.875)); // mid-height station 0
        assertDry(test, level, new Vec3(118.5, 55, 14.5)); // lower station 1
        assertDry(test, level, new Vec3(126.5, 55, -5.5)); // lower city
        assertDry(test, level, new Vec3(-36.5, 41, 10.5)); // covered sewer switch lane
        assertDry(test, level, new Vec3(-54.5, 18, -5.5)); // deep underpass

        assertWalk(test, level, new Vec3(66.5, 54, 127.5), new Vec3(66.5, 54, 124.5), RilgarCity.STATION_2_STAND);
        assertGround(test, level, "quay stair's upper step", new Vec3(66.5, 55, 128.75), .01);
        assertGround(test, level, "quay stair's lower step", new Vec3(66.5, 54.5, 128.25), .01);
        assertWalk(test, level, RilgarCity.STATION_4_STAND, new Vec3(44.5, 83, 53.5),
                new Vec3(37.5, 83, 53.5), new Vec3(37.5, 83, 47.5), RilgarCity.HOST_STAND);
        assertWalk(test, level, new Vec3(13.5, 83, 72.5), new Vec3(12.5, 83, 53.5),
                new Vec3(36.5, 83, 53.5));
        assertWalk(test, level, new Vec3(107.5, 55, 101.5), new Vec3(107.5, 55, 109.5));
        assertDry(test, level, new Vec3(107.5, 58, 105.5)); // distinct tide gate roof
        assertDry(test, level, new Vec3(46.5, 108, 38.5)); // skyline roof
        assertDry(test, level, new Vec3(84.5, 53, 118.5));
        assertDry(test, level, new Vec3(86.5, 53, 118.5));
        test.assertTrue(level.getFluidState(new BlockPos(85, 52, 118)).isSource()
                        && level.getFluidState(new BlockPos(-61, 17, -8)).isSource(),
                "The waterfront stepping gap and sewer sump must have independent water");
        test.assertFalse(level.getBlockState(new BlockPos(61, 55, 122)).isSolidRender(level, new BlockPos(61, 55, 122)),
                "City terrain intrudes into the station 2 overhang");
        test.assertTrue(RilgarRaceCourse.isOutOfBounds(RilgarCity.LANDING), "City landing expanded race bounds");

        assertWalk(test, level, new Vec3(12.5, 83, 53.5), new Vec3(12.5, 83, 42.5),
                new Vec3(1.5, 83, 42.5), new Vec3(1.5, 83, 38.5));
        for (int y = 41; y < 83; y++) {
            var rung = level.getBlockState(new BlockPos(2, y, 38));
            test.assertTrue(rung.getBlock() instanceof LadderBlock && rung.getValue(LadderBlock.FACING) == Direction.EAST,
                    "Plaza shaft lost its continuous climb at y=" + y);
            test.assertTrue(level.getBlockState(new BlockPos(5, y, 38)).isAir(), "Plaza shaft blocked at y=" + y);
        }
        assertWalk(test, level, new Vec3(6.5, 41, 38.5), new Vec3(6.5, 41, 36.5), new Vec3(-9.5, 41, 36.5),
                new Vec3(-9.5, 41, 21.5), new Vec3(-36.5, 41, 21.5), new Vec3(-36.5, 41, 5.5));
        System.out.println("P124 NATIVE CITY PASS: exact landing, docks, host paths, roof/road/water, plaza shaft and sewer");
    }

    private static void assertWalk(GameTestHelper test, ServerLevel level, Vec3... path) {
        for (int part = 1; part < path.length; part++) {
            Vec3 from = path[part - 1];
            Vec3 to = path[part];
            int steps = (int) Math.ceil(from.distanceTo(to) * 4);
            for (int step = 0; step <= steps; step++) {
                assertDry(test, level, from.lerp(to, step / (double) steps));
            }
        }
    }

    private static void assertDry(GameTestHelper test, ServerLevel level, Vec3 feet) {
        var body = new AABB(feet.x - .3, feet.y, feet.z - .3, feet.x + .3, feet.y + 1.8, feet.z + .3);
        for (var chunk : NovalisTerrainSupport.requiredChunks(body)) level.getChunk(chunk.x, chunk.z);
        test.assertTrue(NovalisTerrainSupport.hasSafeSupport(level, null, body), "Unsafe city footing at " + feet);
    }

    private static AABB body(Vec3 feet) {
        return new AABB(feet.x - .39, feet.y, feet.z - .39, feet.x + .39, feet.y + 2, feet.z + .39);
    }

    private static void assertGround(GameTestHelper test, ServerLevel course, String site, Vec3 point, double tolerance) {
        course.getChunkAt(BlockPos.containing(point));
        for (var mode : new ClipContext.Block[] {ClipContext.Block.COLLIDER, ClipContext.Block.OUTLINE,
                ClipContext.Block.VISUAL}) {
            var result = hit(course, point.add(0, 0.6, 0), point.add(0, -0.6, 0), mode);
            test.assertTrue(result.getType() == HitResult.Type.BLOCK
                            && Math.abs(result.getLocation().y - point.y) <= tolerance,
                    site + " did not have a fitted " + mode + " shape: " + result.getLocation());
        }
    }

    private static BlockHitResult hit(ServerLevel course, Vec3 from, Vec3 to, ClipContext.Block mode) {
        return course.clip(new ClipContext(from, to, mode, ClipContext.Fluid.NONE, CollisionContext.empty()));
    }
}
