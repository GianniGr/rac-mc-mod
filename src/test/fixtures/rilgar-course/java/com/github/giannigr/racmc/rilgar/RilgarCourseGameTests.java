package com.github.giannigr.racmc.rilgar;

import static com.github.giannigr.racmc.rilgar.RilgarCourseTransform.sourceToWorld;

import com.github.giannigr.racmc.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.rilgar.RilgarRaceCourse.Pose;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.level.ServerLevel;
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
        test.succeed();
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
