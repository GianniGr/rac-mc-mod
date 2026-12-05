package com.github.giannigr.racmc.gameplay.collision;

import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Synthetic geometry, real server player bounds, vanilla movement and block collision. */
@GameTestHolder("racmc_triangle_mesh")
@PrefixGameTestTemplate(false)
public final class TriangleMeshGameTests {
    private static final double TOLERANCE = 1e-6;

    @GameTest(template = "empty")
    public static void rampAndSharedEdge(GameTestHelper helper) {
        ramp(helper.getLevel(), helper.absolutePos(new BlockPos(1, 1, 1)));
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void diagonalAndLowOverhead(GameTestHelper helper) {
        diagonalAndCeiling(helper.getLevel(), helper.absolutePos(new BlockPos(1, 1, 1)));
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void stackedFloorsAndEmbeddedSpawn(GameTestHelper helper) {
        stackedAndSpawn(helper.getLevel(), helper.absolutePos(new BlockPos(1, 1, 1)));
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void placedBlockSeamAndRayPrecedence(GameTestHelper helper) {
        seamAndRays(helper.getLevel(), helper.absolutePos(new BlockPos(1, 1, 1)));
        helper.succeed();
    }

    static void ramp(ServerLevel level, BlockPos origin) {
        Course course = new Course(level, origin);
        course.quad(new Vec3(0, 0, 0), new Vec3(8, 4, 0), new Vec3(8, 4, 8), new Vec3(0, 0, 8));
        TriangleMesh mesh = course.mesh();
        ServerPlayer player = course.player(1.5, .9, 6.5);
        check(!mesh.overlaps(player.getBoundingBox()), "Ramp start must permit contact");
        TriangleMesh.Slide slide = move(player, mesh, new Vec3(5, 0, -5));
        check(slide.contacts().size() == 1, "Coplanar ramp seam snagged: " + slide);
        course.expect(player, 5.5, 2.9, 1.5);
        check(mesh.sweep(player.getBoundingBox(), new Vec3(0, -.125, 0)).contact().isPresent(),
                "Player lost support on the other ramp triangle");
        System.out.println("P137 RAMP PASS one contact across shared edge; feet=" + course.local(player));
    }

    static void diagonalAndCeiling(ServerLevel level, BlockPos origin) {
        Course course = new Course(level, origin);
        course.quad(new Vec3(2, 0, 7), new Vec3(7, 0, 2), new Vec3(7, 4, 2), new Vec3(2, 4, 7));
        ServerPlayer player = course.player(2.5, 0, 3);
        TriangleMesh.Slide diagonal = move(player, course.mesh(), new Vec3(6, 0, 0));
        check(diagonal.contacts().size() == 1 && diagonal.contacts().getFirst().normal().z < -.7,
                "Diagonal wall did not resolve on the diagonal: " + diagonal);
        course.expect(player, 6.95, 0, 1.45);
        Vec3 diagonalFeet = course.local(player);

        course.triangles.clear();
        course.floor(0, 8, 0);
        course.floor(4, 8, 1.5);
        course.place(player, 1.5, 0, 1.5);
        TriangleMesh.Slide underCeiling = move(player, course.mesh(), new Vec3(6, 0, 0));
        check(underCeiling.contacts().size() == 1 && underCeiling.contacts().getFirst().normal().x < -.99,
                "Standing player failed to meet the low overhead edge: " + underCeiling);
        course.expect(player, 3.7, 0, 1.5);
        course.place(player, 5, -.8, 1.5);
        // A separate underside hit: keep only the ceiling so there is no floor crossing at the starting pose.
        TriangleMesh ceiling = new TriangleMesh(course.triangles.subList(2, 4));
        TriangleMesh.Slide rising = move(player, ceiling, new Vec3(0, 4, 0));
        check(rising.contacts().getFirst().normal().y < -.99, "Ceiling was not two-sided");
        course.expect(player, 5, 1.5 - player.getBbHeight(), 1.5);
        System.out.println("P137 DIAGONAL/CEILING PASS wall feet=" + diagonalFeet + "; underside feet=" + course.local(player));
    }

    static void stackedAndSpawn(ServerLevel level, BlockPos origin) {
        Course course = new Course(level, origin);
        course.floor(0, 8, 0);
        course.floor(0, 8, 4);
        TriangleMesh mesh = course.mesh();
        ServerPlayer player = course.player(2, 7, 2);
        move(player, mesh, new Vec3(0, -12, 0));
        course.expect(player, 2, 4, 2);
        course.place(player, 2, 1.9, 2);
        move(player, mesh, new Vec3(0, -12, 0));
        course.expect(player, 2, 0, 2);
        AABB anchor = player.getBoundingBox();
        check(!mesh.overlaps(anchor) && level.noCollision(player, anchor), "Expected a clear authored anchor");
        check(mesh.sweep(anchor, new Vec3(0, -.125, 0)).contact().isPresent(), "Anchor lacks support");

        course.place(player, 2, 3.5, 2);
        check(mesh.overlaps(player.getBoundingBox()), "Embedded spawn must be detected");
        TriangleMesh.Slide rejected = move(player, mesh, new Vec3(6, 2, 0));
        check(rejected.embedded() && rejected.steps().isEmpty(), "Embedded start was not rejected: " + rejected);
        course.expect(player, 2, 3.5, 2);
        course.place(player, 2, 0, 2); // Explicit fixture anchor; the kernel never teleports.
        check(player.getBoundingBox().equals(anchor), "Fixture recovery selected a different anchor");
        System.out.println("P137 STACK/SPAWN PASS upper=4 lower=0 embedded rejected and explicit anchor accepted");
    }

    static void seamAndRays(ServerLevel level, BlockPos origin) {
        Course course = new Course(level, origin);
        course.floor(0, 9, 0);
        TriangleMesh floor = course.mesh();
        ServerPlayer player = course.player(8, 0, 1.5);
        BlockPos seam = origin.offset(9, 0, 1);
        check(!floor.overlaps(new AABB(seam)), "A block adjoining the floor edge must fit");
        check(floor.overlaps(new AABB(course.world(7, -.5, 1), course.world(8, .5, 2))),
                "A collision volume crossing the floor must be rejected");
        level.setBlockAndUpdate(seam, Blocks.STONE.defaultBlockState());
        move(player, floor, new Vec3(3, -.25, 0));
        course.expect(player, 9 - player.getBbWidth() / 2, 0, 1.5);
        check(player.horizontalCollision, "Placed seam was not resolved by vanilla Entity.move");
        level.setBlockAndUpdate(seam, Blocks.AIR.defaultBlockState());
        move(player, floor, new Vec3(1, 0, 0));
        course.expect(player, 10 - player.getBbWidth() / 2, 0, 1.5);

        course.triangles.clear();
        course.quad(new Vec3(6, 0, 0), new Vec3(6, 0, 3), new Vec3(6, 3, 3), new Vec3(6, 3, 0));
        TriangleMesh wall = course.mesh();
        Vec3 from = course.world(1, .5, 1.5);
        Vec3 to = course.world(10, .5, 1.5);
        assertRay(level, player, wall, from, to, origin, -1, 6);
        assertRay(level, player, wall, from, to, origin, 8, 6);
        assertRay(level, player, wall, from, to, origin, 4, 4);
        assertRay(level, player, wall, from, to, origin, 6, 6);
        System.out.println("P137 BLOCK/RAY PASS native stop at seam, removal frees motion; mesh/vanilla nearest, vanilla tie");
    }

    private static void assertRay(ServerLevel level, ServerPlayer player, TriangleMesh wall, Vec3 from, Vec3 to,
                                  BlockPos origin, int blockX, int expectedX) {
        BlockPos block = origin.offset(blockX, 0, 1);
        if (blockX >= 0) {
            level.setBlockAndUpdate(block, Blocks.STONE.defaultBlockState());
        }
        HitResult vanilla = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        TriangleMesh.RayHit mesh = wall.clip(from, to).orElseThrow();
        boolean meshWins = vanilla.getType() == HitResult.Type.MISS
                || from.distanceTo(mesh.point()) + TOLERANCE < from.distanceTo(vanilla.getLocation());
        check(meshWins == (blockX < 0 || blockX > 6), "Incorrect hit precedence with block x=" + blockX);
        Vec3 hit = meshWins ? mesh.point() : vanilla.getLocation();
        check(Math.abs(hit.x - origin.getX() - expectedX) < TOLERANCE, "Incorrect hit position: " + hit);
        if (blockX >= 0) {
            level.setBlockAndUpdate(block, Blocks.AIR.defaultBlockState());
        }
    }

    private static TriangleMesh.Slide move(ServerPlayer player, TriangleMesh mesh, Vec3 requested) {
        TriangleMesh.Slide slide = mesh.slide(player.getBoundingBox(), requested);
        for (Vec3 step : slide.steps()) {
            Vec3 start = player.position();
            player.move(MoverType.SELF, step);
            check(!mesh.overlaps(player.getBoundingBox()), "Native move left the player embedded");
            if (player.position().distanceToSqr(start.add(step)) > TOLERANCE * TOLERANCE) {
                // This fixture does not attempt another mesh step after native axis/step clipping.
                break;
            }
        }
        return slide;
    }

    private static void check(boolean passed, String message) {
        if (!passed) {
            throw new AssertionError(message);
        }
    }

    private static final class Course {
        private final ServerLevel level;
        private final Vec3 origin;
        private final List<TriangleMesh.Triangle> triangles = new ArrayList<>();

        Course(ServerLevel level, BlockPos origin) {
            this.level = level;
            this.origin = Vec3.atLowerCornerOf(origin);
        }

        void quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d) {
            triangles.add(new TriangleMesh.Triangle(a.add(origin), b.add(origin), c.add(origin)));
            triangles.add(new TriangleMesh.Triangle(a.add(origin), c.add(origin), d.add(origin)));
        }

        void floor(double minX, double maxX, double y) {
            quad(new Vec3(minX, y, 0), new Vec3(maxX, y, 0), new Vec3(maxX, y, 8), new Vec3(minX, y, 8));
        }

        TriangleMesh mesh() {
            return new TriangleMesh(triangles);
        }

        ServerPlayer player(double x, double y, double z) {
            ServerPlayer player = new ServerPlayer(level.getServer(), level,
                    new GameProfile(UUID.randomUUID(), "triangle_probe"), ClientInformation.createDefault());
            place(player, x, y, z);
            return player;
        }

        void place(ServerPlayer player, double x, double y, double z) {
            Vec3 feet = world(x, y, z);
            player.setPos(feet.x, feet.y, feet.z);
            player.setOnGround(false);
        }

        Vec3 world(double x, double y, double z) {
            return origin.add(x, y, z);
        }

        Vec3 local(ServerPlayer player) {
            return player.position().subtract(origin);
        }

        void expect(ServerPlayer player, double x, double y, double z) {
            Vec3 expected = new Vec3(x, y, z);
            check(local(player).distanceToSqr(expected) < TOLERANCE * TOLERANCE,
                    "Expected feet " + expected + ", got " + local(player));
        }
    }
}
