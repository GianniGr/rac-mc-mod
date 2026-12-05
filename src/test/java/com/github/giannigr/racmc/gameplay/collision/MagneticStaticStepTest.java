package com.github.giannigr.racmc.gameplay.collision;

import static com.github.giannigr.racmc.gameplay.collision.MagneticStaticStep.Status.*;
import static com.github.giannigr.racmc.gameplay.collision.MagneticSurfaceProbeTest.admission;
import static com.github.giannigr.racmc.gameplay.collision.MagneticSurfaceProbeTest.scene;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.collision.MagneticStaticStep.Eligibility;
import com.github.giannigr.racmc.gameplay.collision.MagneticStaticStep.Pose;
import com.github.giannigr.racmc.gameplay.collision.MagneticStaticStep.State;
import com.github.giannigr.racmc.gameplay.collision.MagneticSurfaceProbe.Admission;
import com.github.giannigr.racmc.gameplay.collision.MagneticSurfaceProbe.Scene;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class MagneticStaticStepTest {
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final Vec3 RIGHT = new Vec3(1, 0, 0);
    private static final Vec3 EDGE_LOW = new Vec3(0, 0, -3);
    private static final Vec3 EDGE_HIGH = new Vec3(0, 0, 3);
    private static final double TRACK = .25;
    private static final Triangle FLOOR = new Triangle(EDGE_LOW, new Vec3(-3, 0, 0), EDGE_HIGH);
    private static final Triangle WALL = new Triangle(EDGE_LOW, EDGE_HIGH, new Vec3(0, -3, 0));
    private static final Vec3 WALL_SOLE = new Vec3(0, -.55, TRACK);
    private static final Pose START = new Pose(new Vec3(-.55, .04, TRACK), UP, RIGHT);
    private static final Eligibility WORN = new Eligibility(true, true, true);
    private static final Eligibility NO_BOOTS = new Eligibility(true, false, true);
    // Independent asymmetric body, including a fitted sole clearance. This is a test shape,
    // with an actual rotated collision volume, and carries no Minecraft-player dimensions.
    private static final AABB BODY = new AABB(-.18, .045, -.12, .14, 1.35, .28);

    @Test
    void fitsConvexFloorToVerticalWallAndContinuesUsingLocalDown() {
        var scene = scene(corner());
        State start = acquired(scene);
        var fit = MagneticStaticStep.advance(scene, new Eligibility(true, true, false), start, BODY,
                WALL_SOLE.add(.03, 0, 0), RIGHT).fit().orElseThrow();
        assertVector(UP, start.pose().up());
        assertVector(new Vec3(-.55, 0, TRACK), start.pose().sole());
        assertVector(new Vec3(0, 0, TRACK), fit.path().get(1).sole());
        assertVector(fit.path().get(1).sole(), fit.path().get(2).sole());
        assertVector(WALL_SOLE, fit.state().pose().sole());
        assertVector(RIGHT, fit.state().pose().up());
        assertVector(UP.reverse(), fit.state().pose().right());
        assertEquals(0xa2, fit.state().contact().rawSurfaceByte());
        var alongWall = new Vec3(0, -1.15, -.4);
        assertVector(alongWall, MagneticStaticStep.advance(scene, WORN, fit.state(), BODY,
                alongWall.add(.02, 0, 0), RIGHT).fit().orElseThrow().state().pose().sole());
    }

    @Test
    void fitsDifferentFloorToRampGeometryWithAnObliqueCrossing() {
        var ramp = new Triangle(EDGE_LOW, EDGE_HIGH, new Vec3(3, -3, 0));
        var scene = scene(admission(List.of(FLOOR, ramp), List.of(2, 0x22), 2));
        var target = new Vec3(.48, -.48, .9);
        var expectedUp = new Vec3(1, 1, 0).normalize();
        var fit = MagneticStaticStep.advance(scene, WORN, acquired(scene), BODY,
                target.add(0, .04, 0), UP).fit().orElseThrow();
        assertVector(target, fit.state().pose().sole());
        assertVector(expectedUp, fit.state().pose().up());
        assertVector(new Vec3(1, -1, 0).normalize(), fit.state().pose().right());
        assertTrue(fit.path().get(1).sole().z > TRACK);
        assertTrue(fit.path().get(1).sole().z < target.z);
    }

    @Test
    void clearEndpointsCannotAuthorizeASeamArcThroughRealTriangleGeometry() {
        var scene = scene(corner());
        State start = acquired(scene);
        var clear = MagneticStaticStep.advance(scene, WORN, start, BODY, WALL_SOLE, RIGHT).fit().orElseThrow();
        var patch = new Triangle(new Vec3(.62, .65, .21), new Vec3(.7, .65, .21), new Vec3(.65, .65, .29));
        var blocker = new TriangleMesh(List.of(patch));
        // The entire floor and wall translation legs miss the patch, even at their seam endpoints.
        assertFalse(blocker.overlaps(BODY.move(clear.path().get(1).sole())));
        var tiltedBoxAtSeam = new AABB(BODY.minY, -BODY.maxX, BODY.minZ, BODY.maxY, -BODY.minX, BODY.maxZ)
                .move(clear.path().get(2).sole());
        assertFalse(blocker.overlaps(tiltedBoxAtSeam));
        // Pull the obstruction into the actual 45-degree body's sole frame to verify interior contact.
        Vec3 pivot = clear.path().get(1).sole();
        var midpointBlocker = new TriangleMesh(List.of(new Triangle(
                unrotate45(patch.a().subtract(pivot)), unrotate45(patch.b().subtract(pivot)),
                unrotate45(patch.c().subtract(pivot)))));
        assertTrue(midpointBlocker.overlaps(BODY));

        var withBakedBlocker = scene(admission(List.of(FLOOR, WALL, patch), List.of(2, 0xa2, 7), 3));
        assertEquals(BLOCKED, MagneticStaticStep.advance(withBakedBlocker, WORN, acquired(withBakedBlocker),
                BODY, WALL_SOLE, RIGHT).status());
        var placed = new TriangleMesh.Placed(blocker, Vec3.ZERO, new AABB(.62, .65, .21, .7, .65, .29));
        var withMover = new Scene(scene.admission(), area -> true, List.of(placed), List.of());
        assertEquals(BLOCKED, MagneticStaticStep.advance(withMover, WORN, start, BODY, WALL_SOLE, RIGHT).status());
    }

    @Test
    void foreignSolidBlocksOnlyTheTranslationAndAnEnclosingVolumeBlocksAnEmbeddedStart() {
        var scene = scene(corner());
        State start = acquired(scene);
        var between = new AABB(-.31, .75, .21, -.29, .85, .29);
        var blocked = new Scene(scene.admission(), area -> true, List.of(), List.of(between));
        assertEquals(BLOCKED, MagneticStaticStep.advance(blocked, WORN, start, BODY, WALL_SOLE, RIGHT).status());
        var aroundUpperBody = new AABB(-.85, .15, -.25, -.25, 1.6, .75);
        var embedded = new Scene(scene.admission(), area -> true, List.of(), List.of(aroundUpperBody));
        assertEquals(BLOCKED, MagneticStaticStep.acquire(embedded, WORN, START, BODY).status());
        assertEquals(BLOCKED, MagneticStaticStep.advance(embedded, WORN, start, BODY, WALL_SOLE, RIGHT).status());
        assertEquals(FITTED, MagneticStaticStep.advance(scene, WORN, start, BODY, WALL_SOLE, RIGHT).status());
    }

    @Test
    void aBakedFaceIntersectingTheInitialBodyHoldsEvenWhenTheSoleProbeIsClear() {
        var intrudingFace = new Triangle(new Vec3(-.6, .75, .21), new Vec3(-.6, .9, .25),
                new Vec3(-.6, .75, .29));
        var scene = scene(admission(List.of(FLOOR, WALL, intrudingFace), List.of(2, 2, 7), 3));
        var held = MagneticStaticStep.acquire(scene, WORN, START, BODY);
        assertEquals(BLOCKED, held.status());
        assertTrue(held.fit().isEmpty());
    }

    @Test
    void translatesAcrossACoplanarSplitWithoutReorientingTheBody() {
        var continuedFloor = new Triangle(EDGE_LOW, EDGE_HIGH, new Vec3(3, 0, 0));
        var scene = scene(admission(List.of(FLOOR, continuedFloor), List.of(2, 2), 2));
        var target = new Vec3(.48, 0, -.2);
        var fit = MagneticStaticStep.advance(scene, WORN, acquired(scene), BODY,
                target.add(0, .04, 0), UP).fit().orElseThrow();
        assertVector(target, fit.state().pose().sole());
        assertVector(UP, fit.state().pose().up());
        assertVector(RIGHT, fit.state().pose().right());
    }

    @Test
    void gapVertexOnlyAndNonManifoldContactsHoldTheStep() {
        var gappedWall = shifted(WALL, new Vec3(.001, 0, 0));
        var singleVertex = new Triangle(EDGE_LOW, EDGE_HIGH.add(0, -.01, 0), WALL.c());
        for (var targetWall : List.of(gappedWall, singleVertex)) {
            var scene = scene(admission(List.of(FLOOR, targetWall), List.of(2, 2), 2));
            assertEquals(UNFITTED, MagneticStaticStep.advance(scene, WORN, acquired(scene), BODY,
                    WALL_SOLE.add(.02, 0, 0), RIGHT).status());
        }
        var third = new Triangle(EDGE_LOW, EDGE_HIGH, new Vec3(2, -1, 0));
        var branched = scene(admission(List.of(FLOOR, WALL, third), List.of(2, 2, 2), 3));
        assertEquals(UNFITTED, MagneticStaticStep.advance(branched, WORN, acquired(branched), BODY,
                WALL_SOLE, RIGHT).status());
        var insideCornerWall = new Triangle(EDGE_LOW, new Vec3(0, 3, 0), EDGE_HIGH);
        var insideCorner = scene(admission(List.of(
                new Triangle(FLOOR.a(), FLOOR.c(), new Vec3(3, 0, 0)), insideCornerWall), List.of(2, 2), 2));
        var start = MagneticStaticStep.acquire(insideCorner, WORN,
                new Pose(new Vec3(.55, .04, TRACK), UP, RIGHT), BODY).fit().orElseThrow().state();
        assertEquals(BLOCKED, MagneticStaticStep.advance(insideCorner, WORN, start, BODY,
                new Vec3(.02, .55, TRACK), RIGHT).status());
    }

    @Test
    void missingStaleAndUnloadedViewsNeverReturnAMove() {
        var admission = corner();
        State start = acquired(scene(admission));
        assertEquals(NO_SUPPORT, MagneticStaticStep.advance(scene(admission), WORN, start, BODY,
                new Vec3(.8, .5, TRACK), UP).status());
        assertEquals(UNAVAILABLE, MagneticStaticStep.advance(scene(null), WORN, start, BODY, WALL_SOLE, RIGHT).status());
        // Deliberately reuse the exact same mesh and digest under a new admission.
        var replacement = scene(new Admission(admission.collision()));
        assertEquals(STALE, MagneticStaticStep.advance(replacement, WORN, start, BODY, WALL_SOLE, RIGHT).status());
        var onlyRayLoaded = new Scene(admission, area -> area.getZsize() < .1, List.of(), List.of());
        var unloaded = MagneticStaticStep.advance(onlyRayLoaded, WORN, start, BODY, WALL_SOLE, RIGHT);
        assertEquals(UNAVAILABLE, unloaded.status());
        assertTrue(unloaded.fit().isEmpty());
    }

    @Test
    void freshEntryRequiresWornItemAllowedModeAndNearGroundAndGearLossCanRetryOnlyWhenEligible() {
        var scene = scene(corner());
        for (var denied : List.of(NO_BOOTS, new Eligibility(false, true, true), new Eligibility(true, true, false))) {
            assertEquals(INELIGIBLE, MagneticStaticStep.acquire(scene, denied, START, BODY).status());
        }
        assertEquals(NO_SUPPORT, MagneticStaticStep.acquire(scene, WORN,
                new Pose(WALL_SOLE.add(.06, 0, 0), UP, RIGHT), BODY).status());
        assertEquals(NO_SUPPORT, MagneticStaticStep.acquire(scene, WORN, new Pose(START.sole().add(0, .3, 0),
                UP, RIGHT), BODY).status());
        State start = acquired(scene);
        var lost = MagneticStaticStep.advance(scene, NO_BOOTS, start, BODY, WALL_SOLE, RIGHT);
        assertEquals(INELIGIBLE, lost.status());
        assertTrue(lost.fit().isEmpty());
        var reacquired = MagneticStaticStep.acquire(scene, WORN, start.pose(), BODY).fit().orElseThrow().state();
        assertEquals(FITTED, MagneticStaticStep.advance(scene, WORN, reacquired, BODY, WALL_SOLE, RIGHT).status());
    }

    private static State acquired(Scene scene) {
        return MagneticStaticStep.acquire(scene, WORN, START, BODY).fit().orElseThrow().state();
    }

    private static Admission corner() {
        return admission(List.of(FLOOR, WALL), List.of(0x62, 0xa2), 2);
    }

    private static Vec3 unrotate45(Vec3 point) {
        double scale = Math.sqrt(.5);
        return new Vec3((point.x - point.y) * scale, (point.x + point.y) * scale, point.z);
    }

    private static Triangle shifted(Triangle triangle, Vec3 offset) {
        return new Triangle(triangle.a().add(offset), triangle.b().add(offset), triangle.c().add(offset));
    }

    private static void assertVector(Vec3 expected, Vec3 actual) {
        assertTrue(expected.distanceToSqr(actual) < 1e-14, () -> expected + " != " + actual);
    }
}
