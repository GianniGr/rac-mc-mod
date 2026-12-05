package com.github.giannigr.racmc.gameplay.race;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.games.rac1.asset.level.RilgarRacerMedia.Path;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarRacerMedia.Point;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarRacerMedia.Routes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class OriginalRivalMotionTest {
    private static final double SPEED = .26;
    private static final Path LANE = path(point(-10), point(-8), point(-6), point(-4), point(-2));

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void launchAndRampUseNearbyTriangleGroundEvenWhenRailHeightIsWrong() {
        var triangles = new ArrayList<Triangle>();
        surface(triangles, -15, 0, 0, 0);
        surface(triangles, 0, 10, 0, 3);
        surface(triangles, 10, 60, 3, 3);
        surface(triangles, -15, 60, 6, 6);
        var mesh = new TriangleMesh(triangles);
        var rival = rival(mesh, path(point(13), point(15), point(17)), () -> 0);
        assertEquals(new Vec3(-10, 0, 0), rival.feet());
        assertEquals(-90, rival.yaw(), 1e-6);
        for (int step = 0; step < 65; step++) {
            double previousX = rival.feet().x;
            rival.step(SPEED);
            assertTrue(rival.feet().x > previousX);
            assertEquals(Math.max(0, rival.feet().x * .3), rival.feet().y, 1e-6);
            assertFalse(rival.airborne());
        }
        assertNull(OriginalRivalMotion.launchFeet(LANE, new TriangleMesh(List.of())));
    }

    @Test
    void groundedRacerKeepsFullPlanarStepOverTheCrest() {
        var triangles = new ArrayList<Triangle>();
        surface(triangles, -15, 0, 0, 0);
        surface(triangles, 0, 4, 0, 2.4);
        surface(triangles, 4, 60, 2.4, 2.4);
        var rival = rival(new TriangleMesh(triangles), gapJump(), () -> 0);
        boolean sweptCrest = false;
        for (int step = 0; step < 65; step++) {
            double previousX = rival.feet().x;
            var seam = rival.step(SPEED);
            if (seam != null && Math.abs(seam.x - 4) < 1e-8) sweptCrest = true;
            assertEquals(SPEED, rival.feet().x - previousX, 1e-8);
            assertFalse(rival.airborne());
        }
        assertTrue(sweptCrest);
        assertEquals(2.4, rival.feet().y, 1e-8);
    }

    @Test
    void continuousMotionDoesNotCrossAWallEvenWithGroundOnItsFarSide() {
        var triangles = new ArrayList<Triangle>();
        surface(triangles, -15, 60, 0, 0);
        wall(triangles, 3);
        var rival = rival(new TriangleMesh(triangles), path(point(13), point(15), point(17)), () -> 0);
        for (int i = 0; i < 80; i++) rival.step(SPEED);
        assertEquals(3, rival.feet().x, 1e-3);
        assertEquals(0, rival.feet().y, 1e-3);
    }

    @Test
    void raisedProbeClearsALowSideButStillFindsTheLowerLandingOrARealWall() {
        var triangles = new ArrayList<Triangle>();
        surface(triangles, 1.2, 4, -.05, -.05);
        var low = new Vec3(1, -.2, -10);
        var high = new Vec3(1, .14, 10);
        triangles.add(new Triangle(low, new Vec3(1, .14, -10), high));
        triangles.add(new Triangle(low, high, new Vec3(1, -.2, 10)));
        var start = new Vec3(0, .1, 0);
        var end = new Vec3(2, -.1, 0);
        var mesh = new TriangleMesh(triangles);
        assertEquals(1, OriginalRivalMotion.clipLateral(mesh, start, end, 0).point().x, 1e-8);
        var landing = OriginalRivalMotion.clipLateral(mesh, start, end, .25);
        assertEquals(-.05, landing.point().y, 1e-8);
        assertEquals(1, landing.normal().y, 1e-8);
        wall(triangles, 1);
        assertEquals(1, OriginalRivalMotion.clipLateral(new TriangleMesh(triangles), start, end, .25).point().x, 1e-8);
    }

    @Test
    void smallCurbPublishesTheRaisedPathToItsSupportedTop() {
        var triangles = new ArrayList<Triangle>();
        surface(triangles, -15, 3, 0, 0);
        surface(triangles, 3, 60, .12, .12);
        var low = new Vec3(3, 0, -10);
        var high = new Vec3(3, .12, 10);
        triangles.add(new Triangle(low, new Vec3(3, .12, -10), high));
        triangles.add(new Triangle(low, high, new Vec3(3, 0, 10)));
        var rival = rival(new TriangleMesh(triangles), gapJump(), () -> 0);
        boolean sweptRise = false;
        for (int step = 0; step < 70; step++) {
            var before = rival.feet();
            var seam = rival.step(.24);
            if (seam != null && seam.x == before.x) {
                assertEquals(.12, seam.y, 1e-8);
                assertTrue(rival.feet().x > 3);
                sweptRise = true;
            }
        }
        assertTrue(sweptRise);
        assertEquals(.12, rival.feet().y, 1e-8);
        assertFalse(rival.airborne());
    }

    @Test
    void stepDownCarriesMeasuredFootprintSupportThenPublishesAcrossAndDownInOrder() {
        var blocks = new StepDownBlocks();
        var motion = atStepDown(new TriangleMesh(stepDown(3)), RilgarRacers.nativeClearance(bounds -> blocks));
        double paceStep = .24 * OriginalRivalMotion.STEPS;
        var pace = new RaceRival.Pace(paceStep, paceStep, paceStep, 0, 0, 0, 0, 0, paceStep, paceStep, paceStep);
        var rival = new RaceRival(0, pace, motion, new RilgarRaceInstallation().route());
        rival.tick(1, false, List.of());
        var from = rival.position();
        var pieces = rival.tick(2, false, List.of());
        assertEquals(4, pieces.size());
        assertEquals(from, pieces.getFirst().from());
        assertEquals(3.20, pieces.get(0).to().x, 1e-8);
        assertEquals(.12, pieces.get(0).to().y, 1e-8);
        assertEquals(3.44, pieces.get(1).to().x, 1e-8);
        assertEquals(.12, pieces.get(1).to().y, 1e-8);
        assertEquals(3.44, pieces.get(2).to().x, 1e-8);
        assertEquals(0, pieces.get(2).to().y, 1e-8);
        double time = 0;
        for (var piece : pieces) {
            assertEquals(from, piece.from());
            assertEquals(time, piece.startFraction());
            from = piece.to();
            time = piece.endFraction();
        }
        assertEquals(1, time);
        assertEquals(rival.position(), from);
        assertEquals(3.68, from.x, 1e-8);
        assertFalse(motion.airborne());
    }

    @Test
    void slowerPaceMeasuresUpperSupportForAsManySubstepsAsNeeded() {
        var motion = atStepDown(new TriangleMesh(stepDown(3)), bounds -> true);
        for (int step = 1; step <= 8; step++) {
            var seam = motion.step(.05);
            assertEquals(2.96 + step * .05, motion.feet().x, 1e-8);
            assertEquals(.12, motion.feet().y, 1e-8);
            assertNull(seam);
        }
        var across = motion.step(.05);
        assertNotNull(across);
        assertEquals(3.41, across.x, 1e-8);
        assertEquals(.12, across.y, 1e-8);
        assertEquals(0, motion.feet().y, 1e-8);
        assertFalse(motion.airborne());
    }

    @Test
    void vetoedAuthoredTakeoffRetriesWithoutSpendingTheFlight() {
        var mesh = new TriangleMesh(stepDown(15, 15));
        var branch = path(point(13), point(16.6), point(18.9, 0, 0, 1),
                point(22), point(25, .12, 0, 2), point(29), point(33));
        var routes = new Routes(line(), List.of(branch), List.of(LANE));
        var start = OriginalRivalMotion.launchFeet(LANE, mesh);
        assertNotNull(start);
        var blocks = new StepDownBlocks();
        var motion = new OriginalRivalMotion(routes, 0, mesh, start, () -> 99,
                RilgarRacers.nativeClearance(bounds -> blocks.loaded ? blocks : null));
        var control = new OriginalRivalMotion(routes, 0, mesh, start, () -> 99, bounds -> true);
        for (int step = 0; step < 105; step++) {
            assertNull(motion.step(.24));
            control.step(.24);
            assertFalse(motion.airborne());
        }
        assertEquals(15.20, motion.feet().x, 1e-8);
        assertEquals(.12, motion.feet().y, 1e-8);
        var carried = motion.feet();
        float heading = motion.yaw();
        blocks.loaded = false;
        for (int step = 0; step < 30; step++) {
            assertNull(motion.step(.24));
            assertEquals(carried, motion.feet());
            assertEquals(heading, motion.yaw());
            assertFalse(motion.airborne());
        }
        blocks.loaded = true;
        assertNull(motion.step(.24));
        control.step(.24);
        assertEquals(15.44, motion.feet().x, 1e-8);
        assertTrue(motion.airborne());
        assertTrue(motion.feet().y > .12);
        boolean landed = false;
        for (int step = 0; step < 80; step++) {
            assertEquals(control.feet(), motion.feet());
            assertEquals(control.airborne(), motion.airborne());
            landed |= !motion.airborne();
            assertEquals(control.step(.24), motion.step(.24));
        }
        assertTrue(landed);
    }

    @Test
    void coplanarDeckReachesTheSameLandingAcrossFaceOrders() {
        for (double stride : List.of(.05, .08, .10, .12, .17, .24, .26)) {
            for (double split : List.of(2.65, 2.72, 2.78, 2.82, 2.86, 2.90, 2.94)) {
                var tiles = new ArrayList<Triangle>();
                surface(tiles, -15, split, .12, .12);
                surface(tiles, split, 3, .12, .12);
                for (var order : List.of(tiles, tiles.reversed())) {
                    var triangles = new ArrayList<>(order);
                    surface(triangles, 3, 60, 0, 0);
                    var motion = atStepDown(new TriangleMesh(triangles), bounds -> true);
                    for (int step = 0; step < 30; step++) motion.step(stride);
                    String geometry = "stride=" + stride + ", split=" + split;
                    assertEquals(2.96 + 30 * stride, motion.feet().x, 1e-8, geometry);
                    assertEquals(0, motion.feet().y, 1e-8, geometry);
                    assertFalse(motion.airborne(), geometry);
                }
            }
        }
    }

    @Test
    void partialSharedEdgesSupportTheSameStepDownAsConformingTiles() {
        for (double stride : List.of(.06, .12, .24)) {
            double start = 3.02 - stride;
            double join = 3.04 - stride;
            var triangles = new ArrayList<Triangle>();
            surface(triangles, -15, join, .12, .12);
            surface(triangles, join, 3, .12, .12, -10, 0);
            surface(triangles, join, 3, .12, .12, 0, 10);
            surface(triangles, 3, 60, 0, 0);
            var motion = atStepDown(new TriangleMesh(triangles), start, bounds -> true);
            for (int step = 0; step < 32; step++) motion.step(stride);
            assertEquals(start + 32 * stride, motion.feet().x, 1e-8);
            assertEquals(0, motion.feet().y, 1e-8);
            assertFalse(motion.airborne());
        }
    }

    @Test
    void almostJoinedEdgesCannotContinueTheDepartureDeck() {
        for (double stride : List.of(.06, .12, .24)) {
            for (boolean differentHeight : List.of(false, true)) {
                var triangles = new ArrayList<Triangle>();
                surface(triangles, -15, 3, .12, .12);
                surface(triangles, 3, 60, 0, 0);
                double gap = differentHeight ? 0 : 5e-8;
                double y = differentHeight ? .12 - 5e-8 : .12;
                surface(triangles, 3 + gap, 4.5, y, y, .28, .35);
                var motion = atStepDown(new TriangleMesh(triangles), bounds -> true);
                for (int step = 0; step < 24; step++) assertNull(motion.step(stride));
                assertTrue(motion.feet().x > 3 && motion.feet().x < 3.39);
                assertEquals(.12, motion.feet().y, 1e-8);
                assertFalse(motion.airborne());
            }
        }
    }

    @Test
    void excessiveLocalEdgeCandidatesDoNotAuthorizeStepDownCarry() {
        var triangles = new ArrayList<Triangle>();
        surface(triangles, -15, 2.98, .12, .12);
        for (int duplicate = 0; duplicate < 100; duplicate++) {
            surface(triangles, 2.98, 3, .12, .12);
        }
        surface(triangles, 3, 60, 0, 0);
        var motion = atStepDown(new TriangleMesh(triangles), bounds -> true);
        assertNull(motion.step(.24));
        assertTrue(motion.feet().x < 3);
        assertEquals(.12, motion.feet().y, 1e-8);
    }

    @Test
    void coplanarButDisconnectedDeckCannotTakeOverFromTheCarriedFace() {
        var triangles = stepDown(3);
        // The footprint already overlaps this separate shelf on the first accepted step.
        // The center never goes over it, and there is no shared edge to the departure deck.
        var a = new Vec3(3.55, .12, .28);
        var b = new Vec3(4.5, .12, .28);
        var c = new Vec3(4.5, .12, .35);
        var d = new Vec3(3.55, .12, .35);
        triangles.add(new Triangle(a, b, c));
        triangles.add(new Triangle(a, c, d));
        var motion = atStepDown(new TriangleMesh(triangles), bounds -> true);
        assertNull(motion.step(.24));
        var carried = motion.feet();
        assertEquals(3.20, carried.x, 1e-8);
        assertEquals(.12, carried.y, 1e-8);
        assertNull(motion.step(.24));
        assertEquals(carried, motion.feet());
    }

    @Test
    void verticalFaceEdgeCannotSubstituteForFlatUpperDeck() {
        var triangles = new ArrayList<Triangle>();
        var low = new Vec3(2.5, -.2, .30);
        var high = new Vec3(4.5, .12, .30);
        triangles.add(new Triangle(low, high, new Vec3(4.5, -.2, .30)));
        triangles.add(new Triangle(low, new Vec3(2.5, .12, .30), high));
        surface(triangles, -15, 3, .12, .12);
        surface(triangles, 3, 60, 0, 0);
        var motion = atStepDown(new TriangleMesh(triangles), bounds -> true);
        for (int step = 0; step < 10; step++) assertNull(motion.step(.12));
        // The edge is not a deck; the intact mesh must still veto descent through the wall.
        assertEquals(3.32, motion.feet().x, 1e-8);
        assertEquals(.12, motion.feet().y, 1e-8);
        assertFalse(motion.airborne());
    }

    @Test
    void stepDownRechecksLoadedNativeShapesBeforeBothAcrossAndDescent() {
        var blocks = new StepDownBlocks();
        var motion = atStepDown(new TriangleMesh(stepDown(3)),
                RilgarRacers.nativeClearance(bounds -> blocks.loaded ? blocks : null));
        blocks.loaded = false;
        assertNull(motion.step(.24));
        assertTrue(motion.feet().x < 3);
        blocks.loaded = true;
        assertNull(motion.step(.24));
        var across = motion.feet();
        assertTrue(across.x > 3);
        assertEquals(.12, across.y, 1e-8);

        blocks.loaded = false;
        assertNull(motion.step(.24));
        assertEquals(across, motion.feet());
        blocks.loaded = true;
        blocks.edited = true;
        assertNull(motion.step(.24));
        assertEquals(across, motion.feet());
        blocks.edited = false;
        blocks.rejectDescent = true;
        assertNull(motion.step(.24));
        assertEquals(across, motion.feet());
        blocks.rejectDescent = false;
        assertNotNull(motion.step(.24));
        assertEquals(0, motion.feet().y, 1e-8);
    }

    @Test
    void stepDownWithoutALiveClearanceDependencyKeepsTheStockContact() {
        var motion = atStepDown(new TriangleMesh(stepDown(3)), null);
        for (int step = 0; step < 20; step++) {
            assertNull(motion.step(.24));
            assertFalse(motion.airborne());
        }
        assertEquals(2.964, motion.feet().x, 1e-8);
        assertEquals(.12, motion.feet().y, 1e-8);
    }

    @Test
    void stepDownCannotUseAGapOrPassABakedWallOrLowCeiling() {
        var gap = atStepDown(new TriangleMesh(stepDown(3.8)), bounds -> true);
        assertNull(gap.step(.24));
        assertTrue(gap.airborne());

        var walled = stepDown(3);
        wall(walled, 3.46);
        var overhead = stepDown(3);
        surface(overhead, 3.46, 4, .9, .9);
        for (var triangles : List.of(walled, overhead)) {
            var motion = atStepDown(new TriangleMesh(triangles), bounds -> true);
            assertNull(motion.step(.24));
            assertTrue(motion.feet().x < 3);
        }
    }

    @Test
    void stepDownDoesNotReuseThePriorReceivingSupportAcrossAGap() {
        var triangles = stepDown(3.8);
        surface(triangles, 3, 3.3, 0, 0);
        var motion = atStepDown(new TriangleMesh(triangles), bounds -> true);
        assertNull(motion.step(.24));
        var supportedByUpperDeck = motion.feet();
        assertEquals(3.20, supportedByUpperDeck.x, 1e-8);
        assertEquals(.12, supportedByUpperDeck.y, 1e-8);
        assertNull(motion.step(.24));
        assertEquals(supportedByUpperDeck, motion.feet());
    }

    private static OriginalRivalMotion atStepDown(TriangleMesh mesh, @Nullable Predicate<AABB> clear) {
        return atStepDown(mesh, 2.96, clear);
    }

    private static OriginalRivalMotion atStepDown(TriangleMesh mesh, double start, @Nullable Predicate<AABB> clear) {
        var lane = path(point(start), point(8), point(10), point(12));
        return new OriginalRivalMotion(new Routes(line(), List.of(gapJump()), List.of(lane)),
                0, mesh, new Vec3(start, .12, 0), () -> 0, clear);
    }

    private static List<Triangle> stepDown(double receivingStart) {
        return stepDown(3, receivingStart);
    }

    private static List<Triangle> stepDown(double edge, double receivingStart) {
        var triangles = new ArrayList<Triangle>();
        surface(triangles, -15, edge, .12, .12);
        surface(triangles, receivingStart, 60, 0, 0);
        var low = new Vec3(edge, -.2, -10);
        var high = new Vec3(edge, .12, 10);
        triangles.add(new Triangle(low, new Vec3(edge, .12, -10), high));
        triangles.add(new Triangle(low, high, new Vec3(edge, -.2, 10)));
        return triangles;
    }

    private static final class StepDownBlocks implements CollisionGetter {
        private final WorldBorder border = new WorldBorder();
        private boolean loaded = true;
        private boolean edited;
        private boolean rejectDescent;

        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public BlockGetter getChunkForCollisions(int x, int z) { return this; }
        @Override public List<VoxelShape> getEntityCollisions(Entity entity, AABB area) { return List.of(); }
        @Override public BlockState getBlockState(BlockPos pos) {
            return edited && pos.equals(new BlockPos(3, 1, 0)) ? Blocks.STONE.defaultBlockState()
                    : Blocks.AIR.defaultBlockState();
        }
        @Override public boolean noBlockCollision(Entity entity, AABB area) {
            return (!rejectDescent || area.minY > .1) && CollisionGetter.super.noBlockCollision(entity, area);
        }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public int getHeight() { return 384; }
        @Override public int getMinBuildHeight() { return -64; }
    }

    @Test
    void firstJumpStepFollowsTheConnectedRisingRampThenDeparts() {
        var triangles = risingTakeoffRamp();
        surface(triangles, 16.5, 60, .8388, .8388);
        var motion = rival(new TriangleMesh(triangles), gapJump(), () -> 99);
        double paceStep = SPEED * OriginalRivalMotion.STEPS;
        var pace = new RaceRival.Pace(paceStep, paceStep, paceStep, 0, 0, 0, 0, 0, paceStep, paceStep, paceStep);
        var rider = new RaceRival(0, pace, motion, new RilgarRaceInstallation().route());
        boolean sweptSeam = false;
        boolean departed = false;
        for (int tick = 1; tick <= 62; tick++) {
            var from = rider.position();
            double fraction = 0;
            var pieces = rider.tick(tick, false, List.of());
            for (var piece : pieces) {
                assertEquals(from, piece.from());
                assertEquals(fraction, piece.startFraction());
                from = piece.to();
                fraction = piece.endFraction();
                if (Math.abs(piece.to().x - 14.82) < 1e-8 && pieces.size() > OriginalRivalMotion.STEPS) {
                    assertEquals(.6204, piece.to().y, 1e-8);
                    sweptSeam = true;
                }
            }
            assertEquals(1, fraction);
            assertEquals(rider.position(), from);
            departed |= sweptSeam && motion.airborne() && motion.feet().y > .8388;
        }
        assertTrue(sweptSeam, "the connected change in ramp slope must publish the actual seam");
        assertTrue(departed, "the supported launch must subsequently depart the ramp");
        assertTrue(motion.feet().x > 26, () -> "the synthetic landing must leave room to continue: " + motion.feet());
        assertFalse(motion.airborne());
        assertEquals(.8388, motion.feet().y, 1e-8);
    }

    @Test
    void takeoffContinuationCannotCrossAWallOnTheConnectedRamp() {
        var triangles = risingTakeoffRamp();
        wall(triangles, 14.84);
        var rival = rival(new TriangleMesh(triangles), gapJump(), () -> 99);
        for (int step = 0; step < 150; step++) {
            assertNull(rival.step(SPEED));
            assertTrue(rival.feet().x < 14.84);
        }
        assertTrue(rival.feet().x > 14.5, "the board must actually reach the approach");
    }

    @Test
    void firstJumpStepDoesNotProjectAcrossASeamGapOrOntoAnOverhang() {
        var gap = new ArrayList<Triangle>();
        surface(gap, -15, 12, 0, 0);
        surface(gap, 12, 14.75, 0, .605);
        surface(gap, 14.88, 17.5, .67, 1.34);
        assertTakeoffDoesNotProject(gap);

        var overhang = risingTakeoffRamp();
        surface(overhang, 14.86, 20, .8, .8);
        assertTakeoffDoesNotProject(overhang);
    }

    private static void assertTakeoffDoesNotProject(List<Triangle> triangles) {
        var rival = rival(new TriangleMesh(triangles), gapJump(), () -> 99);
        for (int step = 0; step < 95; step++) rival.step(SPEED);
        assertEquals(14.7, rival.feet().x, 1e-8);
        assertFalse(rival.airborne());
        assertNull(rival.step(SPEED));
        assertTrue(rival.feet().x < 14.75, "a different collision sheet must not be used as rising support");
        assertTrue(rival.airborne());
    }

    @Test
    void rollSelectsBranchAndBothLaneAndBranchMergeAheadOfNearestLinePoint() {
        var triangles = new ArrayList<Triangle>();
        surface(triangles, -15, 60, 0, 0);
        var mesh = new TriangleMesh(triangles);
        var branch = path(point(13), point(15, 0, 1, -1), point(18, 0, 3, -1), point(22, 0, 4, -1),
                point(26, 0, 4, -1), point(29, 0, 2, -1), point(31, 0, 0, -1));
        var rolls = new AtomicInteger();
        var takesBranch = rival(mesh, branch, () -> { rolls.incrementAndGet(); return 99; });
        var staysOnLine = rival(mesh, branch, () -> 0);
        for (int i = 0; i < 130; i++) {
            takesBranch.step(SPEED);
            staysOnLine.step(SPEED);
        }
        assertEquals(1, rolls.get());
        assertTrue(takesBranch.feet().z > 2.5);
        assertEquals(0, staysOnLine.feet().z, 1e-6);
        for (int i = 0; i < 75; i++) takesBranch.step(SPEED);
        assertTrue(takesBranch.feet().x > 40);
        assertTrue(Math.abs(takesBranch.feet().z) < .75);

        var line = line();
        assertEquals(4, OriginalRivalMotion.mergeTarget(line, line.points().getLast().position()));
        // Same-planar-position alternate level must not win over the actual nearest 3D point.
        var stacked = path(point(0, 4, 0, -1), point(0), point(2), point(4), point(6), point(8), point(10));
        assertEquals(6, OriginalRivalMotion.mergeTarget(stacked, Vec3.ZERO));
    }

    @Test
    void branchMarkerLaunchesAcrossAGapAndSettlesOnRealLandingTriangles() {
        var triangles = new ArrayList<Triangle>();
        surface(triangles, -15, 17.5, 0, 0);
        surface(triangles, 20, 60, 0, 0);
        var mesh = new TriangleMesh(triangles);
        // Use the earlier retail jump's marker pair on synthetic geometry.
        var points = new ArrayList<Point>();
        for (int i = 0; i <= 32; i++) points.add(point(13 + i * 3.0 / 32));
        points.add(point(18, 0, 0, 1)); // 33
        for (int i = 34; i < 54; i++) points.add(point(18 + (i - 33) * 7.0 / 21));
        points.add(point(25, 0, 0, 2)); // 54
        points.add(point(29));
        points.add(point(33));
        var branch = new Path(points);
        var rival = rival(mesh, branch, () -> 99);
        var withoutMarkers = rival(mesh, new Path(branch.points().stream()
                .map(p -> new Point(p.position(), -1)).toList()), () -> 99);
        boolean clearedGap = false;
        boolean fellInGap = false;
        for (int i = 0; i < 160; i++) {
            rival.step(SPEED);
            withoutMarkers.step(SPEED);
            if (rival.feet().x > 17.5 && rival.feet().x < 20) {
                assertTrue(rival.airborne());
                assertTrue(rival.feet().y > 0);
                clearedGap = true;
            }
            if (withoutMarkers.feet().x > 17.5 && withoutMarkers.feet().x < 20 && withoutMarkers.feet().y < 0) {
                fellInGap = true;
            }
        }
        assertTrue(clearedGap);
        assertTrue(fellInGap);
        assertTrue(rival.feet().x > 28);
        assertFalse(rival.airborne());
        assertEquals(0, rival.feet().y, 1e-6);
    }

    private static OriginalRivalMotion rival(TriangleMesh mesh, Path branch, IntSupplier roll) {
        var feet = OriginalRivalMotion.launchFeet(LANE, mesh);
        assertNotNull(feet);
        return new OriginalRivalMotion(new Routes(line(), List.of(branch), List.of(LANE)), 0, mesh, feet, roll,
                bounds -> true);
    }

    private static Path line() {
        var points = new ArrayList<Point>();
        for (int x = -1; x <= 59; x += 2) points.add(point(x, 0, 0, x == 15 ? 1 : -1));
        return new Path(points);
    }

    private static Point point(double x) { return point(x, 0, 0, -1); }

    private static Point point(double x, double y, double z, int marker) {
        return new Point(new Vec3(x, y, z), marker);
    }

    private static Path path(Point... points) { return new Path(List.of(points)); }

    private static Path gapJump() {
        return path(point(13), point(16), point(18, 0, 0, 1), point(20), point(22), point(24),
                point(25, 0, 0, 2), point(29), point(33));
    }

    private static List<Triangle> risingTakeoffRamp() {
        var triangles = new ArrayList<Triangle>();
        surface(triangles, -15, 12, 0, 0);
        surface(triangles, 12, 14.82, 0, .6204);
        surface(triangles, 14.82, 16.5, .6204, .8388);
        return triangles;
    }

    private static void wall(List<Triangle> triangles, double x) {
        var a = new Vec3(x, -1, -8);
        var b = new Vec3(x, 5, -8);
        var c = new Vec3(x, 5, 8);
        var d = new Vec3(x, -1, 8);
        triangles.add(new Triangle(a, b, c));
        triangles.add(new Triangle(a, c, d));
    }

    private static void surface(List<Triangle> triangles, double from, double to, double low, double high) {
        surface(triangles, from, to, low, high, -10, 10);
    }

    private static void surface(List<Triangle> triangles, double from, double to, double low, double high,
                                double near, double far) {
        var a = new Vec3(from, low, near);
        var b = new Vec3(to, high, near);
        var c = new Vec3(to, high, far);
        var d = new Vec3(from, low, far);
        triangles.add(new Triangle(a, b, c));
        triangles.add(new Triangle(a, c, d));
    }
}
