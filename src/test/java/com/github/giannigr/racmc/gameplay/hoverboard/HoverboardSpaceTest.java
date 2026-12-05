package com.github.giannigr.racmc.gameplay.hoverboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.Test;

final class HoverboardSpaceTest {
    private static final double EPSILON = 1e-8;
    private static final HoverboardInput.Keys FORWARD =
            new HoverboardInput.Keys(true, true, false, 0, false, false, false, false);

    @Test
    void fullBlockStepKeepsBothHeadOnAndAngledTravel() {
        var fixture = curb();
        for (double lateral : List.of(0.0, .08)) {
            var body = boardAndRider(new Vec3(.5, 64, .5));
            var request = new Vec3(lateral, -.004, .1875);
            assertStep(fixture, body, fixture.move(body, request, true), request, 1);
        }
    }

    @Test
    void landingJustBeforeACurbCanCarryTheSameMovementOverIt() {
        var fixture = curb();
        for (float yaw : List.of(0f, 30f)) {
            var motion = cruising(yaw);
            for (int step = 0; step < 8; step++) {
                motion.advance(FORWARD, false, false);
                double fall = motion.displacement().y;
                motion.contacts(false, fall, fall, false);
            }
            motion.advance(FORWARD, false, false);
            // Same speed and distance to the curb: the angled board lands before reaching it.
            var body = boardAndRider(new Vec3(.5, 64.015625, 1 - HoverboardSpace.WIDTH / 2.0 - .175));
            var request = motion.displacement();
            var path = fixture.move(body, request, false);
            double rise = yaw == 0 ? .984375 : -.015625;
            assertStep(fixture, body, path, request, rise);
            assertEquals(new Vec3(0, -.015625, 0), path.offsets().getFirst(),
                    "the accepted path must first land on the low side");
            motion.contacts(true, request.y, path.end().y, path.blocked());
            assertEquals(request.horizontalDistance(), motion.displacement().horizontalDistance(), EPSILON);

            var next = body.move(path.end());
            motion.advance(FORWARD, true, false);
            var nextRequest = motion.displacement();
            assertStep(fixture, next, fixture.move(next, nextRequest, true), nextRequest, yaw == 0 ? 0 : 1);
        }
    }

    @Test
    void onlyAShallowDownwardFloorContactCanStepDuringLanding() {
        var fixture = curb();
        var body = boardAndRider(new Vec3(.5, 64.015625, .5));
        for (double vertical : List.of(.04, -.01, -.09)) {
            var request = new Vec3(0, vertical, .1875);
            var path = fixture.move(body, request, false);
            assertTrue(path.blocked());
            assertTrue(path.end().z < request.z);
            assertEquals(Math.max(vertical, -.015625), path.end().y, EPSILON);
        }
    }

    @Test
    void wallsLowCeilingsAndMissingReceivingAreasStillBlockTheStep() {
        var body = boardAndRider(new Vec3(.5, 64, .5));
        var request = new Vec3(0, -.004, .1875);
        var wall = curb();
        wall.set(0, 65, 1, Blocks.STONE.defaultBlockState());
        assertBlocked(wall.move(body, request, true), request);

        var ceiling = curb();
        ceiling.set(0, 66, 1, Blocks.STONE.defaultBlockState());
        assertBlocked(ceiling.move(body, request, true), request);

        var unloaded = curb();
        unloaded.loaded = false;
        var stopped = unloaded.move(body, request, true);
        assertEquals(Vec3.ZERO, stopped.end());
        assertTrue(stopped.offsets().isEmpty());
        assertTrue(stopped.blocked());
    }

    @Test
    void passingAboveAShortObstacleWithoutHigherReceivingSupportDoesNotStep() {
        var fixture = new Fixture();
        fixture.set(0, 63, 0, Blocks.STONE.defaultBlockState());
        fixture.set(0, 64, 1, Blocks.STONE.defaultBlockState());
        var body = boardAndRider(new Vec3(.5, 64, .5));
        var request = new Vec3(0, -.004, 2);
        assertBlocked(fixture.move(body, request, true), request);
    }

    @Test
    void connectedTriangleRampStillGivesThePlayerBoardARampJump() {
        var fixture = new Fixture();
        fixture.set(0, 63, 0, Blocks.STONE.defaultBlockState());
        var a = new Vec3(-2, 64, 1);
        var b = new Vec3(2, 64, 1);
        var c = new Vec3(2, 64.6, 2);
        var d = new Vec3(-2, 64.6, 2);
        fixture.mesh = new TriangleMesh(List.of(new TriangleMesh.Triangle(a, c, b),
                new TriangleMesh.Triangle(a, d, c)));
        var body = boardAndRider(new Vec3(.5, 64, .55));
        var motion = cruising(0);
        motion.advance(FORWARD, true, false);
        var request = motion.displacement();
        var path = fixture.move(body, request, true);
        assertTrue(path.end().y > .04 && path.end().y <= HoverboardSpace.RAMP_STEP);
        assertStep(fixture, body, path, request, path.end().y);
        motion.contacts(true, request.y, path.end().y, path.blocked());
        var jump = new HoverboardInput.Keys(true, true, false, 0, true, true, false, false);
        motion.beginTick(jump, false);
        assertTrue(motion.advance(jump, true, false));
        assertTrue(motion.rampJump());
    }

    private static HoverboardMotion cruising(float yaw) {
        var motion = new HoverboardMotion();
        motion.reset(yaw, true);
        motion.beginTick(FORWARD, false);
        for (int step = 0; step < 60; step++) {
            motion.advance(FORWARD, true, false);
            motion.contacts(true, motion.displacement().y, 0, false);
        }
        return motion;
    }

    @Test
    void raisedRaceSoleClearsALowBakedEdgeButKeepsNativeWallsAndTheOriginalFloor() {
        var a = new Vec3(-2, 64, 1);
        var b = new Vec3(2, 64, 1);
        var c = new Vec3(2, 64.15, 1);
        var d = new Vec3(-2, 64.15, 1);
        var floor = Shapes.create(new AABB(-2, 63, -2, 2, 64, 2));
        var wall = Shapes.create(new AABB(-2, 64, 1, 2, 64.15, 1.5));
        var mesh = new TriangleMesh(List.of(new TriangleMesh.Triangle(a, c, b),
                new TriangleMesh.Triangle(a, d, c)));
        var body = boardAndRider(new Vec3(.5, 64.025, .5));
        var delta = new Vec3(0, -.05, .2);
        assertTrue(TriangleMovement.resolve(mesh, body, delta, List.of(floor), false, 0).displacement().z < delta.z);
        var raised = TriangleMovement.resolveWithRaisedBakedSole(mesh, body, delta, List.of(floor), .25);
        assertEquals(delta.z, raised.z, EPSILON);
        assertEquals(-.025, raised.y, EPSILON);
        var nativeWall = TriangleMovement.resolveWithRaisedBakedSole(mesh, body, delta, List.of(floor, wall), .25);
        assertTrue(nativeWall.z < delta.z);
        var tall = new TriangleMesh(List.of(new TriangleMesh.Triangle(a, c.add(0, 1, 0), b),
                new TriangleMesh.Triangle(a, d.add(0, 1, 0), c.add(0, 1, 0))));
        assertTrue(TriangleMovement.resolveWithRaisedBakedSole(tall, body, delta, List.of(floor), .25).z < delta.z);
    }

    private static void assertStep(Fixture fixture, AABB body, HoverboardSpace.Path path, Vec3 request, double rise) {
        assertEquals(request.x, path.end().x, EPSILON);
        assertEquals(request.z, path.end().z, EPSILON);
        assertEquals(rise, path.end().y, EPSILON);
        assertFalse(path.blocked(), "a complete step must not scrub the board's momentum");
        var sum = path.offsets().stream().reduce(Vec3.ZERO, Vec3::add);
        assertEquals(0, sum.distanceTo(path.end()), EPSILON);
        for (var offset : path.offsets()) {
            assertEquals(0, fixture.clip(body, offset).distanceTo(offset), EPSILON, "published segment must sweep clear");
            body = body.move(offset);
        }
    }

    private static void assertBlocked(HoverboardSpace.Path path, Vec3 request) {
        assertTrue(path.blocked());
        assertTrue(path.end().z < request.z);
        assertEquals(0, path.end().y, EPSILON);
    }

    private static AABB boardAndRider(Vec3 feet) {
        double half = HoverboardSpace.WIDTH / 2.0;
        var deck = new AABB(-half, 0, -half, half, HoverboardSpace.HEIGHT, half).move(feet);
        var rider = EntityType.PLAYER.getDimensions().makeBoundingBox(feet.add(0, HoverboardSpace.DECK, 0));
        return deck.minmax(rider);
    }

    private static Fixture curb() {
        var fixture = new Fixture();
        for (int x = -1; x <= 1; x++) {
            fixture.set(x, 63, 0, Blocks.STONE.defaultBlockState());
            fixture.set(x, 64, 1, Blocks.STONE.defaultBlockState());
        }
        return fixture;
    }

    private static final class Fixture implements CollisionGetter {
        private static final Method VANILLA_CLIP = vanillaClip();
        private final Map<BlockPos, BlockState> blocks = new HashMap<>();
        private final WorldBorder border = new WorldBorder();
        private TriangleMesh mesh;
        private boolean loaded = true;

        void set(int x, int y, int z, BlockState state) {
            blocks.put(new BlockPos(x, y, z), state);
        }

        HoverboardSpace.Path move(AABB body, Vec3 delta, boolean grounded) {
            return HoverboardSpace.move(body, delta, grounded, area -> loaded, this::clip);
        }

        private Vec3 clip(AABB box, Vec3 delta) {
            var sweep = box.expandTowards(delta);
            var shapes = new ArrayList<VoxelShape>();
            getBlockCollisions(null, sweep).forEach(shapes::add);
            if (mesh != null && TriangleMovement.near(mesh, sweep)) {
                return TriangleMovement.resolve(mesh, box, delta, shapes, false, 0).displacement();
            }
            // Use the axis sweep called by Entity.collideBoundingBox, with fixture block colliders.
            try {
                return (Vec3) VANILLA_CLIP.invoke(null, delta, box, shapes);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }

        private static Method vanillaClip() {
            try {
                var method = Entity.class.getDeclaredMethod("collideWithShapes", Vec3.class, AABB.class, List.class);
                method.setAccessible(true);
                return method;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }

        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public BlockGetter getChunkForCollisions(int x, int z) { return loaded ? this : null; }
        @Override public List<VoxelShape> getEntityCollisions(Entity entity, AABB body) { return List.of(); }
        @Override public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public int getHeight() { return 384; }
        @Override public int getMinBuildHeight() { return -64; }
    }
}
