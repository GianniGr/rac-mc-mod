package com.github.giannigr.racmc.gameplay.collision;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeProbe.Airborne;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeProbe.Floor;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeProbe.MissingFloor;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeProbe.Phase;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeProbe.Ray;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeProbe.RayMode;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeProbe.Status;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import org.junit.jupiter.api.Test;

class Rac1LedgeGrabTest {
    private static final double TOP = 1.5;
    private static final Vec3 FEET = new Vec3(-.38, .55, 0);
    private static final Vec3 FORWARD = new Vec3(1, 0, 0);
    private static final Rac1LedgeHang.Controls NEUTRAL = new Rac1LedgeHang.Controls(false, false, false);
    private static final Rac1LedgeHang.Controls JUMP = new Rac1LedgeHang.Controls(true, false, false);
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final Rac1LedgeProbe.Sample APPROACH = atStep(0);
    private static final TriangleMesh LEDGE = mesh(true, true);

    @Test
    void requiresAnEligibleTopAnOpposingWallAndAnActualFreeEdge() {
        var ledge = lines(LEDGE);
        var result = contact(APPROACH).geometry();
        assertEquals(TOP, result.top().hit().point().y, 1e-8);
        assertEquals(0x5f, result.top().surfaceType());
        assertEquals(-1, result.outward().x, 1e-8);
        assertEquals(TOP - 1.43 * .75, result.hangFeet().y, 1e-8);
        assertTrue(result.lastSupported().x >= 0);
        assertTrue(result.firstFree().x < 0 && result.firstFree().x > -.03 * .75);
        assertEquals(Status.MISS, find(APPROACH, lines(mesh(true, false))).status());
        assertEquals(Status.MISS, find(APPROACH, lines(mesh(false, true))).status());
        assertEquals(Status.REJECTED, Rac1LedgeProbe.find(APPROACH, .75, id -> 0x69, ledge).status());
        assertEquals(Status.REJECTED, Rac1LedgeProbe.find(APPROACH, .75, id -> 0x6c, ledge).status());
        assertEquals(Status.REJECTED, Rac1LedgeProbe.find(APPROACH, .75, id -> 0x83, ledge).status());
        assertEquals(new Rac1LedgeProbe.Result(Phase.EDGE, Status.REJECTED, null),
                find(APPROACH, (from, to, mode) -> from.y - to.y == .75
                        ? new Ray(Status.HIT, new TriangleMesh.RayHit(0, .5, from.lerp(to, .5), UP))
                        : ledge.clip(from, to, mode)));
    }

    @Test
    void refusesInvalidGroundFastAscentAndNeutralIneligibleSamples() {
        var ledge = lines(LEDGE);
        assertNull(find(sample(0, floor(0, .16), 0, Airborne.FALLING), ledge).contact());
        assertNull(find(sample(0, floor(0, Double.NaN), 0, Airborne.FALLING), ledge).contact());
        assertNull(find(sample(0, floor(0, 0), .05, Airborne.JUMPING), ledge).contact());
        assertNull(find(sample(0, floor(0, 0), 0, Airborne.INELIGIBLE), ledge).contact());
        assertNull(find(sample(0, floor(0, 0), 0, null), ledge).contact());
        assertNotNull(find(sample(0, floor(0, 0), 0, Airborne.JUMPING), ledge).contact());
    }

    @Test
    void nativeApproachUsesTheAcceptedEndpointOnEitherSideOfTheApexWithoutLookahead() {
        var ledge = lines(LEDGE);
        var actual = new Vec3(.20, -.10, 0);
        var close = new Rac1LedgeProbe.Sample(0, 0, FEET, actual, FORWARD, floorUnder(0, FEET),
                .3, 0, Airborne.FALLING);
        assertEquals(Status.CONTACT, Rac1LedgeProbe.findNative(close, .75, id -> 0x5f, ledge).status());

        var far = FEET.add(-.40, 0, 0);
        var farEndpoint = new Rac1LedgeProbe.Sample(0, 0, far, actual, FORWARD, floorUnder(0, far),
                .3, 0, Airborne.FALLING);
        assertEquals(Status.MISS, Rac1LedgeProbe.findNative(farEndpoint, .75, id -> 0x5f, ledge).status());
        var rising = new Rac1LedgeProbe.Sample(0, 0, FEET, new Vec3(.02, .001, 0), FORWARD,
                floorUnder(0, FEET), .3, 0, Airborne.JUMPING);
        assertEquals(Status.CONTACT, Rac1LedgeProbe.findNative(rising, .75, id -> 0x5f, ledge).status());
        var fast = new Rac1LedgeProbe.Sample(0, 0, FEET, new Vec3(.02, .14, 0), FORWARD,
                floorUnder(0, FEET), .3, 0, Airborne.JUMPING);
        assertEquals(Status.REJECTED, Rac1LedgeProbe.findNative(fast, .75, id -> 0x5f, ledge).status());

        var contact = Rac1LedgeProbe.findNative(close, .75, id -> 0x5f, ledge).contact();
        assertEquals(0, new Rac1LedgeHang().observeNative(close, contact, true, NEUTRAL).key());
        var walking = new Rac1LedgeProbe.Sample(0, 0, FEET, new Vec3(.10, -.10, 0), FORWARD,
                floorUnder(0, FEET), .3, 0, Airborne.FALLING);
        contact = Rac1LedgeProbe.findNative(walking, .75, id -> 0x5f, ledge).contact();
        assertEquals(1, new Rac1LedgeHang().observeNative(walking, contact, true, NEUTRAL).key());
    }

    @Test
    void broaderVerticalWindowStillRechecksTheSameLipAndRejectsAnUnreachableTop() {
        var ledge = lines(LEDGE);
        for (double y : new double[]{.30, .75}) {
            var feet = new Vec3(FEET.x, y, FEET.z);
            var approach = new Rac1LedgeProbe.Sample(0, 0, feet, new Vec3(.02, .03, 0), FORWARD,
                    floorUnder(0, feet), .3, 0, Airborne.JUMPING);
            var result = Rac1LedgeProbe.findNative(approach, .75, id -> 0x5f, ledge);
            assertEquals(Status.CONTACT, result.status());
            assertEquals(Status.HIT,
                    Rac1LedgeProbe.recheck(result.contact(), feet, .3, floorUnder(1, feet), id -> 0x5f, ledge));
        }
        var feet = FEET.add(0, -.35, 0);
        var below = new Rac1LedgeProbe.Sample(0, 0, feet, new Vec3(.02, .03, 0), FORWARD,
                floorUnder(0, feet), .3, 0, Airborne.JUMPING);
        assertNull(Rac1LedgeProbe.findNative(below, .75, id -> 0x5f, ledge).contact());
    }

    @Test
    void staleFloorAndUnloadedRaysCannotMasqueradeAsLoadedMisses() {
        var ledge = lines(LEDGE);
        assertEquals(new Rac1LedgeProbe.Result(Phase.GROUND, Status.REJECTED, null),
                find(sample(1, floor(0, 0), 0, Airborne.FALLING), ledge));
        assertEquals(new Rac1LedgeProbe.Result(Phase.GROUND, Status.MISS, null),
                find(sample(1, MissingFloor.LOADED_MISS, 0, Airborne.FALLING), ledge));
        assertEquals(new Rac1LedgeProbe.Result(Phase.GROUND, Status.UNAVAILABLE, null),
                find(sample(1, MissingFloor.UNAVAILABLE, 0, Airborne.FALLING), ledge));
        assertEquals(new Rac1LedgeProbe.Result(Phase.TOP, Status.UNAVAILABLE, null),
                find(APPROACH, (from, to, mode) -> Ray.UNAVAILABLE));
        assertEquals(new Rac1LedgeProbe.Result(Phase.EDGE, Status.UNAVAILABLE, null),
                find(APPROACH, (from, to, mode) -> mode == RayMode.PHYSICAL && from.y > to.y && from.x < 0
                        ? Ray.UNAVAILABLE : ledge.clip(from, to, mode)));
    }

    @Test
    void frontOnlyProbeDoesNotChangeTheExistingTwoSidedRay() {
        var wall = mesh(false, true);
        var outside = new Vec3(-1, 1, 0);
        var inside = new Vec3(1, 1, 0);
        assertTrue(wall.clipFront(outside, inside).isPresent());
        assertTrue(wall.clipFront(inside, outside).isEmpty());
        assertTrue(wall.clip(inside, outside).isPresent());
    }

    @Test
    void backFacingBakedClearanceAndCoincidentAppendedFacesObstruct() {
        var left = new Vec3(-.2, TOP - .1, -1);
        var right = new Vec3(-.2, TOP - .1, 1);
        var above = new Vec3(-.2, TOP + .15, 0);
        var clearance = LEDGE.withAdditionalTriangles(List.of(new Triangle(right, left, above)));
        assertTrue(clearance.clipFront(new Vec3(-.38, TOP + .0375, 0), new Vec3(.03, TOP + .0375, 0)).isEmpty());
        assertEquals(new Rac1LedgeProbe.Result(Phase.TOP_LINE, Status.OBSTRUCTED, null),
                find(APPROACH, lines(clearance)));

        var a = new Vec3(0, TOP, -1);
        var b = new Vec3(0, TOP, 1);
        var c = new Vec3(2, TOP, 1);
        var d = new Vec3(2, TOP, -1);
        var appended = LEDGE.withAdditionalTriangles(List.of(new Triangle(c, b, a), new Triangle(d, c, a)));
        assertEquals(new Rac1LedgeProbe.Result(Phase.TOP, Status.OBSTRUCTED, null),
                find(APPROACH, (from, to, mode) -> Rac1LedgeProbe.clipMesh(appended, LEDGE.size(), from, to, mode)));
    }

    @Test
    void backFacingBakedSurfaceDoesNotCountAsFreeEdgeSpace() {
        double y = TOP - .1;
        var a = new Vec3(-.07, y, -1);
        var b = new Vec3(-.07, y, 1);
        var c = new Vec3(0, y, 1);
        var d = new Vec3(0, y, -1);
        var ledgeWithShelf = LEDGE.withAdditionalTriangles(List.of(new Triangle(c, b, a), new Triangle(d, c, a)));
        var result = find(APPROACH, lines(ledgeWithShelf));
        assertEquals(Status.CONTACT, result.status());
        assertTrue(result.contact().geometry().firstFree().x < -.07);
    }

    @Test
    void probeCRechecksThePinnedEdgeFromLiveFeetAndRefusesMissingOrEditedCoverage() {
        var anchor = contact(APPROACH);
        var feet = anchor.geometry().hangFeet();
        var floor = floorUnder(1, feet);
        var ledge = lines(LEDGE);
        assertEquals(Status.HIT, Rac1LedgeProbe.recheck(anchor, FEET, .3, floorUnder(1, FEET), id -> 0x5f, ledge));
        assertEquals(Status.HIT, Rac1LedgeProbe.recheck(anchor, feet, .3, floor, id -> 0x5f, ledge));
        var remote = feet.add(-.2, 0, 0);
        assertEquals(Status.MISS, Rac1LedgeProbe.recheck(anchor, remote, .3, floorUnder(1, remote), id -> 0x5f, ledge));
        assertEquals(Status.UNAVAILABLE,
                Rac1LedgeProbe.recheck(anchor, feet, .3, MissingFloor.UNAVAILABLE, id -> 0x5f, ledge));
        assertEquals(Status.UNAVAILABLE, Rac1LedgeProbe.recheck(anchor, feet, .3, floor, id -> 0x5f,
                (from, to, mode) -> from.y > to.y && from.x < 0 && mode == RayMode.PHYSICAL
                        ? Ray.UNAVAILABLE : ledge.clip(from, to, mode)));

        assertEquals(Status.OBSTRUCTED, Rac1LedgeProbe.recheck(anchor, feet, .3, floor, id -> 0x5f,
                (from, to, mode) -> from.y == to.y && mode == RayMode.PHYSICAL
                        ? Ray.BLOCKED : ledge.clip(from, to, mode)));
    }

    @Test
    void ordinaryGrabPullsBeforeTheClimbArcSweepsToDryBakedSupport() {
        var anchor = contact(APPROACH);
        var geometry = anchor.geometry();
        var hang = new Rac1LedgeHang();
        assertEquals(Rac1LedgeHang.Action.HOLD, hang.step(APPROACH, anchor, true, true, NEUTRAL).action());
        var feet = APPROACH.feet();
        var body = new AABB(-.3, 0, -.3, .3, 1.8, .3);
        for (int step = 1; step <= 15; step++) {
            assertEquals(Status.HIT, Rac1LedgeProbe.recheck(anchor, feet, .3, floorUnder(step, feet), id -> 0x5f, lines(LEDGE)));
            var pull = hang.continueAt(new Rac1LedgeProbe.Pose(step, step, feet, .3), NEUTRAL);
            assertEquals(Rac1LedgeHang.Action.HOLD, pull.action());
            var moved = TriangleMovement.resolve(LEDGE, body.move(feet), pull.displacement(), List.of(), false, 0);
            assertTrue(TriangleMovement.reaches(moved.displacement(), pull.displacement()));
            feet = feet.add(moved.displacement());
        }
        assertTrue(TriangleMovement.reaches(feet, geometry.hangFeet()));
        assertEquals(Rac1LedgeHang.Action.CLIMB,
                hang.continueAt(new Rac1LedgeProbe.Pose(16, 16, feet, .3), JUMP).action());
        var landing = geometry.lastSupported().subtract(geometry.outward().scale(.10 * .75));
        var climb = new Rac1LedgeClimb(.75, landing);
        int moves = 0;
        double apex = feet.y;
        boolean observedEditBlocked = false;
        for (int step = 0; step < 60 && !TriangleMovement.reaches(feet, landing); step++) {
            var delta = climb.next(feet, TOP);
            assertNotNull(delta, "Climb arc could not reach its receiving centre");
            if (step < 10) assertEquals(Vec3.ZERO, delta);
            if (!delta.equals(Vec3.ZERO)) moves++;
            assertTrue(Math.abs(delta.y) <= 10 * .75 / 60);
            assertTrue(delta.horizontalDistance() <= 2 * .75 / 60 + 1e-8);
            var start = body.move(feet);
            var permitted = TriangleMovement.resolve(LEDGE, start, delta, List.of(), false, 0).displacement();
            assertTrue(TriangleMovement.reaches(permitted, delta), "The climb attempted to move through a baked face");
            if (delta.x > 0) {
                assertTrue(Math.min(feet.y, feet.y + delta.y) > TOP);
                var leadingEdge = start.maxX + delta.x * .5;
                var edit = Shapes.create(new AABB(leadingEdge, TOP, -.5, leadingEdge + .1, TOP + 3, .5));
                var obstructed = TriangleMovement.resolve(LEDGE, start, delta, List.of(edit), false, 0).displacement();
                observedEditBlocked |= !TriangleMovement.reaches(obstructed, delta);
            }
            feet = feet.add(permitted);
            apex = Math.max(apex, feet.y);
        }
        assertTrue(TriangleMovement.reaches(feet, landing));
        assertEquals(2 * .75, apex - geometry.hangFeet().y, 1e-8);
        assertTrue(TriangleMovement.supported(LEDGE, body.move(feet)));
        assertTrue(moves > 20);
        assertTrue(observedEditBlocked);
    }

    @Test
    void climbThatCannotReachTheReceivingCentreEndsAboveTheLip() {
        var geometry = contact(APPROACH).geometry();
        var feet = geometry.hangFeet();
        var climb = new Rac1LedgeClimb(.75, new Vec3(4, TOP, 0));
        for (int step = 0; step < 60; step++) {
            var delta = climb.next(feet, TOP);
            if (delta == null) {
                assertTrue(feet.y > TOP);
                return;
            }
            feet = feet.add(delta);
        }
        fail("Unreachable climb did not release its arc");
    }

    @Test
    void heldJumpDoesNotClimbButAReleasedAndRepressedJumpDoes() {
        var ledge = contact(APPROACH);
        var hang = new Rac1LedgeHang();
        var first = hang.step(APPROACH, ledge, true, true, JUMP);
        assertEquals(Rac1LedgeHang.Action.HOLD, first.action());
        assertEquals(0x20, first.sequence());
        assertEquals(1, first.key());
        assertTrue(first.displacement().length() <= .05 + 1e-10);
        for (int step = 1; step <= 15; step++) {
            assertEquals(Rac1LedgeHang.Action.HOLD, hang.step(atStep(step), null, true, true, JUMP).action());
        }
        assertEquals(0x21, hang.step(atStep(16), null, true, true, NEUTRAL).sequence());
        var climb = hang.step(atStep(17), null, true, true, JUMP);
        assertEquals(Rac1LedgeHang.Action.CLIMB, climb.action());
        assertEquals(0x22, climb.sequence());
        assertEquals(ledge, climb.anchor());
        assertEquals(Vec3.ZERO, climb.displacement());
    }

    @Test
    void freshUnverifiedContactCannotEnterHoldOrRequestMovement() {
        var ledge = contact(APPROACH);
        assertNotNull(ledge);
        var hang = new Rac1LedgeHang();
        var refused = hang.step(APPROACH, ledge, false, true, NEUTRAL);
        assertEquals(Rac1LedgeHang.Action.NONE, refused.action());
        assertEquals(Vec3.ZERO, refused.displacement());
        assertNull(refused.anchor());
        var next = atStep(1);
        assertEquals(Rac1LedgeHang.Action.HOLD, hang.step(next, contact(next), true, true, NEUTRAL).action());
    }

    @Test
    void acquisitionNeedsTheExactSampleAndDuplicateStepsDoNotAdvanceHold() {
        var hang = new Rac1LedgeHang();
        var wrongSample = atStep(0);
        assertEquals(APPROACH, wrongSample);
        assertEquals(Rac1LedgeHang.Action.NONE,
                hang.step(wrongSample, contact(APPROACH), true, true, NEUTRAL).action());
        var next = atStep(1);
        assertEquals(1, hang.step(next, contact(next), true, true, NEUTRAL).key());
        assertEquals(Rac1LedgeHang.Action.NONE, hang.step(atStep(1), null, false, false, JUMP).action());
        assertEquals(2, hang.step(atStep(2), null, true, true, NEUTRAL).key());
    }

    @Test
    void contactLossOrIncompatibleOwnershipDropsAndBlocksImmediateRegrab() {
        var hang = new Rac1LedgeHang();
        assertEquals(Rac1LedgeHang.Action.NONE, hang.step(APPROACH, contact(APPROACH), false, false, NEUTRAL).action());
        var next = atStep(1);
        assertEquals(Rac1LedgeHang.Action.HOLD, hang.step(next, contact(next), true, true, NEUTRAL).action());
        assertEquals(Rac1LedgeHang.Action.DROP, hang.step(atStep(2), null, false, true, JUMP).action());
        for (int step = 3; step < 12; step++) {
            var sample = atStep(step);
            assertEquals(Rac1LedgeHang.Action.NONE, hang.step(sample, contact(sample), true, true, NEUTRAL).action());
        }
        var ready = atStep(12);
        assertEquals(Rac1LedgeHang.Action.HOLD, hang.step(ready, contact(ready), true, true, NEUTRAL).action());
        assertEquals(Rac1LedgeHang.Action.DROP, hang.step(atStep(13), null, true, false, NEUTRAL).action());
    }

    @Test
    void crouchAndBackWithJumpDropButBackAloneStaysHung() {
        var ledge = contact(APPROACH);
        var crouch = new Rac1LedgeHang();
        var back = new Rac1LedgeHang();
        for (var hang : List.of(crouch, back)) {
            hang.step(APPROACH, ledge, true, true, NEUTRAL);
            for (int step = 1; step <= 15; step++) hang.step(atStep(step), null, true, true, NEUTRAL);
        }
        assertEquals(Rac1LedgeHang.Action.DROP, crouch.step(atStep(16), null, true, true,
                new Rac1LedgeHang.Controls(false, true, false)).action());
        assertEquals(Rac1LedgeHang.Action.HOLD, back.step(atStep(16), null, true, true,
                new Rac1LedgeHang.Controls(false, false, true)).action());
        assertEquals(Rac1LedgeHang.Action.DROP, back.step(atStep(17), null, true, true,
                new Rac1LedgeHang.Controls(true, false, true)).action());
    }

    @Test
    void lateralReprobeFindsTheSameLipInEitherDirectionAndRejectsAnEditedBracket() {
        var anchor = contact(APPROACH);
        for (double z : List.of(-.015, .015)) {
            var delta = new Vec3(0, 0, z);
            var feet = anchor.geometry().hangFeet().add(delta);
            var next = Rac1LedgeProbe.reprobeLateral(anchor, delta, .3, floorUnder(1, feet), LEDGE, id -> 0x5f, lines(LEDGE));
            assertNotNull(next);
            assertEquals(feet, next.geometry().hangFeet());
            assertEquals(anchor.geometry().firstFree().add(delta), next.geometry().firstFree());
            assertNull(Rac1LedgeProbe.reprobeLateral(anchor, delta, .3, floorUnder(1, feet), LEDGE, id -> 0x83, lines(LEDGE)));
            assertNull(Rac1LedgeProbe.reprobeLateral(anchor, delta, .3, floorUnder(1, feet), LEDGE, id -> 0x5f,
                    (from, to, mode) -> from.x < 0 && mode == RayMode.PHYSICAL && from.y > to.y
                            ? Ray.UNAVAILABLE : lines(LEDGE).clip(from, to, mode)));
        }
        var beyondOneProbe = new Vec3(0, 0, .25);
        assertNull(Rac1LedgeProbe.reprobeLateral(anchor, beyondOneProbe, .3,
                floorUnder(1, anchor.geometry().hangFeet().add(beyondOneProbe)), LEDGE, id -> 0x5f, lines(LEDGE)));
    }

    @Test
    void shimmySurfaceContinuityCrossesAnActualSeamButCannotBridgeAParallelIsland() {
        var a = new Vec3(0, 0, 0);
        var b = new Vec3(0, 0, 1);
        var c = new Vec3(1, 0, 0);
        var d = new Vec3(1, 0, 1);
        var mesh = new TriangleMesh(List.of(new Triangle(a, b, c), new Triangle(c, b, d),
                new Triangle(c.add(.01, 0, 0), d.add(.01, 0, 0), c.add(1.01, 0, 0))));
        var before = new TriangleMesh.RayHit(0, .5, new Vec3(.48, 0, .5), UP);
        var after = new TriangleMesh.RayHit(1, .5, new Vec3(.52, 0, .5), UP);
        var island = new TriangleMesh.RayHit(2, .5, new Vec3(1.01, 0, .5), UP);
        assertTrue(mesh.followsSurface(before, after));
        assertTrue(mesh.followsSurface(after, before));
        assertFalse(mesh.followsSurface(after, island));
    }

    private static Rac1LedgeProbe.Sample atStep(int step) {
        return sample(step, floor(step, 0), 0, Airborne.FALLING);
    }

    private static Floor floor(int step, double y) {
        return new Floor(step, step, new Vec3(FEET.x, y, FEET.z), UP);
    }

    private static Floor floorUnder(int step, Vec3 feet) {
        return new Floor(step, step, new Vec3(feet.x, 0, feet.z), UP);
    }

    private static Rac1LedgeProbe.Sample sample(int step, Rac1LedgeProbe.Ground ground,
                                                double verticalStep, Airborne airborne) {
        return new Rac1LedgeProbe.Sample(step, step, FEET, new Vec3(0, verticalStep, 0), FORWARD,
                ground, .3, 0, airborne);
    }

    private static Rac1LedgeProbe.Contact contact(Rac1LedgeProbe.Sample sample) {
        var contact = find(sample, lines(LEDGE)).contact();
        assertNotNull(contact);
        return contact;
    }

    private static Rac1LedgeProbe.Result find(Rac1LedgeProbe.Sample sample, Rac1LedgeProbe.Lines lines) {
        return Rac1LedgeProbe.find(sample, .75, id -> 0x5f, lines);
    }

    private static Rac1LedgeProbe.Lines lines(TriangleMesh mesh) {
        return (from, to, mode) -> Rac1LedgeProbe.clipMesh(mesh, mesh.size(), from, to, mode);
    }

    private static TriangleMesh mesh(boolean top, boolean wall) {
        var faces = new ArrayList<Triangle>();
        Vec3 edgeLeft = new Vec3(0, TOP, -1);
        Vec3 edgeRight = new Vec3(0, TOP, 1);
        if (top) {
            Vec3 backLeft = new Vec3(2, TOP, -1);
            Vec3 backRight = new Vec3(2, TOP, 1);
            faces.addAll(List.of(new Triangle(edgeLeft, edgeRight, backRight),
                    new Triangle(edgeLeft, backRight, backLeft)));
        }
        if (wall) {
            Vec3 lowerLeft = new Vec3(0, 0, -1);
            Vec3 lowerRight = new Vec3(0, 0, 1);
            faces.addAll(List.of(new Triangle(lowerLeft, lowerRight, edgeRight),
                    new Triangle(lowerLeft, edgeRight, edgeLeft)));
        }
        return new TriangleMesh(faces);
    }
}
