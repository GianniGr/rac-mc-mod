package com.github.giannigr.racmc.levels.rac1.aridia;

import com.github.giannigr.racmc.games.rac1.asset.level.AridiaTowerLiftGeometry.BrakeCylinder;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Synthetic coverage of the unregistered translation receiver's independent vetoes. */
public final class AridiaTowerPoseControls {
    private AridiaTowerPoseControls() {}

    public static void main(String[] args) {
        var a = new Vec3(-1, 0, -1);
        var b = new Vec3(-1, 0, 1);
        var c = new Vec3(1, 0, 1);
        var d = new Vec3(1, 0, -1);
        var hull = new TriangleMesh(List.of(new Triangle(a, b, c), new Triangle(a, c, d)));
        var empty = new TriangleMesh(List.of());
        var ceiling = new TriangleMesh(List.of(new Triangle(a.add(0, 2, 0), b.add(0, 2, 0), c.add(0, 2, 0)),
                new Triangle(a.add(0, 2, 0), c.add(0, 2, 0), d.add(0, 2, 0))));
        var rider = new AridiaTowerPose.Occupant(new UUID(0, 1), new AABB(-.3, 0, -.3, .3, 1.8, .3), true, true);
        var block = new AABB(-.5, 2, -.5, .5, 2.2, .5);
        var other = new AridiaTowerPose.Occupant(new UUID(0, 2), block, false, false);
        var cover = new AABB(-4, -4, -4, 4, 4, 4);
        var up = new Vec3(0, .3, 0);
        var carried = List.of(rider);
        var clear = new AridiaTowerPose.Loaded(empty, empty, cover, List.of(), List.of(), List.of(), carried);
        check(AridiaTowerPose.riderClear(hull, Vec3.ZERO, rider, up, clear, carried), "valid carry was vetoed");
        var nativeSolid = new AridiaTowerPose.Loaded(ceiling, empty, cover, List.of(), List.of(), List.of(), carried);
        var supplemental = new AridiaTowerPose.Loaded(empty, ceiling, cover, List.of(), List.of(), List.of(), carried);
        var nativeHazard = new AridiaTowerPose.Loaded(empty, empty, cover, List.of(block), List.of(), List.of(), carried);
        var edit = new AridiaTowerPose.Loaded(empty, empty, cover, List.of(), List.of(block), List.of(), carried);
        var fluid = new AridiaTowerPose.Loaded(empty, empty, cover, List.of(), List.of(), List.of(block), carried);
        var occupied = new AridiaTowerPose.Loaded(empty, empty, cover, List.of(), List.of(), List.of(), List.of(rider, other));
        for (var blocked : List.of(nativeSolid, supplemental, nativeHazard, edit, fluid, occupied)) {
            check(!AridiaTowerPose.riderClear(hull, Vec3.ZERO, rider, up, blocked, carried),
                    "independent rider veto was lost");
        }
        check(!AridiaTowerPose.riderClear(empty, Vec3.ZERO, rider, up, clear, carried), "rider had no deck support");
        check(AridiaTowerPose.hullBlocks(hull, new AABB(-.2, .1, -.2, .2, .2, .2), up),
                "kinematic hull missed a stationary obstacle");
        check(AridiaTowerPose.ownsSole(hull, Vec3.ZERO, rider, clear), "unambiguous grounded sole was rejected");
        var reversed = new TriangleMesh(List.of(new Triangle(a, c, b), new Triangle(a, d, c)));
        var flushNative = new AridiaTowerPose.Loaded(empty, reversed, cover, List.of(), List.of(), List.of(), carried);
        var flushBaked = new AridiaTowerPose.Loaded(reversed, empty, cover, List.of(), List.of(), List.of(), carried);
        var flushEdit = new AridiaTowerPose.Loaded(empty, empty, cover, List.of(),
                List.of(new AABB(-1, -1, -1, 1, 0, 1)), List.of(), carried);
        for (var ambiguous : List.of(flushNative, flushBaked, flushEdit)) {
            check(!AridiaTowerPose.ownsSole(hull, Vec3.ZERO, rider, ambiguous),
                    "competing flush sole was attributed to row 564");
        }
        var airborne = new AridiaTowerPose.Occupant(rider.id(), rider.body(), false, true);
        check(!AridiaTowerPose.ownsSole(hull, Vec3.ZERO, airborne, clear), "airborne sole was attributed to row 564");

        var composed = empty.withAdditionalTriangles(List.of(new Triangle(a, c, b)));
        check(flushNative.matchesPrepared(empty, reversed)
                && !flushNative.matchesPrepared(composed, reversed)
                && !flushNative.matchesPrepared(empty, new TriangleMesh(List.of(new Triangle(a, c, b), new Triangle(a, d, c))))
                && !clear.matchesPrepared(empty, reversed), "mesh binding accepted composed, copied or omitted support");

        var cylinder = new BrakeCylinder(Vec3.ZERO, 2, 17.75);
        var pivot = new Vec3(0, 2, 0);
        var inCylinder = new AridiaTowerPose.BrakeSample(rider.id(), new Vec3(.25, .9, .25));
        check(AridiaTowerPose.shouldBrake(cylinder, pivot, inCylinder, carried),
                "observed below-cylinder actor did not brake");
        var wrongActor = new AridiaTowerPose.BrakeSample(other.id(), inCylinder.bodyPoint());
        var wrongBody = new AridiaTowerPose.BrakeSample(rider.id(), new Vec3(1, .9, 0));
        for (var sample : List.of(wrongActor, wrongBody)) {
            check(!AridiaTowerPose.shouldBrake(cylinder, pivot, sample, carried), "unbound sample caused braking");
        }
        check(!AridiaTowerPose.shouldBrake(cylinder, pivot.add(0, 1.01, 0), inCylinder, carried),
                "out-of-range feet caused braking");
        check(!cylinder.contains(new Vec3(1.5, .9, 1.5)) && !cylinder.contains(new Vec3(2, .9, 0))
                && !cylinder.contains(new Vec3(0, 18, 0)), "braking accepted the square corner, rim or cap exterior");

        var waiting = AridiaTowerLiftMotion.initial();
        check(waiting.propose(OptionalInt.empty(), true, false).equals(waiting),
                "an opposite dock call started the first trip");
        var boarded = waiting.propose(OptionalInt.of(AridiaTowerLift.PLACEMENT), false, false);
        check(boarded.phase() == AridiaTowerLiftMotion.Phase.DESCENDING && boarded.top().equals(waiting.top())
                && AridiaTowerLiftMotion.restore(waiting.save()).orElseThrow().equals(waiting),
                "boarding proposal advanced or persisted the wrong frame");
        System.out.println("ARIDIA 564 POSE CONTROLS PASS");
    }

    private static void check(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}
