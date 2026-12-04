package com.github.giannigr.racmc.race;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.asset.level.RilgarRacerMedia.Path;
import com.github.giannigr.racmc.asset.level.RilgarRacerMedia.Point;
import com.github.giannigr.racmc.asset.level.RilgarRacerMedia.Routes;
import com.github.giannigr.racmc.collision.TriangleMesh;
import com.github.giannigr.racmc.collision.TriangleMesh.Triangle;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class OriginalRivalMotionTest {
    private static final double SPEED = .26;
    private static final Path LANE = path(point(-10), point(-8), point(-6), point(-4), point(-2));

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
    void continuousMotionDoesNotCrossAWallEvenWithGroundOnItsFarSide() {
        var triangles = new ArrayList<Triangle>();
        surface(triangles, -15, 60, 0, 0);
        var a = new Vec3(3, -1, -8);
        var b = new Vec3(3, 5, -8);
        var c = new Vec3(3, 5, 8);
        var d = new Vec3(3, -1, 8);
        triangles.add(new Triangle(a, b, c));
        triangles.add(new Triangle(a, c, d));
        var rival = rival(new TriangleMesh(triangles), path(point(13), point(15), point(17)), () -> 0);
        for (int i = 0; i < 80; i++) rival.step(SPEED);
        assertEquals(3, rival.feet().x, 1e-3);
        assertEquals(0, rival.feet().y, 1e-3);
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
        var branch = path(point(13), point(16), point(18, 0, 0, 1), point(20), point(22), point(24),
                point(25, 0, 0, 2), point(29), point(33));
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
        return new OriginalRivalMotion(new Routes(line(), List.of(branch), List.of(LANE)), 0, mesh, feet, roll);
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

    private static void surface(List<Triangle> triangles, double from, double to, double low, double high) {
        var a = new Vec3(from, low, -10);
        var b = new Vec3(to, high, -10);
        var c = new Vec3(to, high, 10);
        var d = new Vec3(from, low, 10);
        triangles.add(new Triangle(a, b, c));
        triangles.add(new Triangle(a, c, d));
    }
}
