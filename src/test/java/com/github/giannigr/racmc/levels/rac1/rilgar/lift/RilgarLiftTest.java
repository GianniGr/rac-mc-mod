package com.github.giannigr.racmc.levels.rac1.rilgar.lift;

import static com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotionTest.PLAZA;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLift.Actor;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLift.Live;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLift.Result;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.Phase;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftMotion.State;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class RilgarLiftTest {
    private static final UUID ID = new UUID(0, 1);
    private static final List<Triangle> DECK = List.of(
            new Triangle(new Vec3(-2, 0, -2), new Vec3(-2, 0, 2), new Vec3(2, 0, -2)),
            new Triangle(new Vec3(2, 0, 2), new Vec3(2, 0, -2), new Vec3(-2, 0, 2)));
    private static final State MOVING = new State(Phase.MOVING, true, true, .5f, .004f, 0, 0);
    private static final RilgarLift.Space CLEAR = region -> Optional.of(new Live(List.of(), List.of(), List.of()));

    @Test
    void scriptedDeckAdvancesThroughBakedShaftButActorsCannotCrossIt() {
        Vec3 pivot = PLAZA.pose(.5f).pivot();
        TriangleMesh shaft = shaft(pivot, 1.5);
        RilgarLift lift = lift(shaft);
        var old = lift.accepted();
        var rider = actor(pivot, true);
        assertTrue(old.deck().overlaps(new AABB(pivot.add(1.49, -.01, -.2), pivot.add(1.51, .01, .2))));
        assertTrue(shaft.overlaps(new AABB(pivot.add(1.49, -.01, -.2), pivot.add(1.51, .01, .2))));
        var blocked = TriangleMovement.resolve(shaft, rider.body(), new Vec3(2, 0, 0), List.of(), true, 0);
        assertTrue(blocked.displacement().x < 2);
        assertTrue(shaft.clip(pivot.add(0, 1, 0), pivot.add(2, 1, 0)).isPresent());
        var step = lift.propose(old, List.of(rider), List.of(ID), CLEAR);
        assertEquals(Result.ACCEPTED, step.result());
        assertTrue(step.after().pose().pivot().y > old.pose().pivot().y);
        assertEquals(1, step.carries().size());
        assertTrue(TriangleMovement.supported(step.after().deck(), rider.body().move(step.carries().getFirst().displacement())));
        assertTrue(lift.commit(step));
        assertFalse(lift.commit(step));
        assertEquals(Result.STALE, lift.propose(old, List.of(rider), List.of(ID), CLEAR).result());
    }

    @Test
    void unloadedLiveObstructionAndRiderArcRefuseWithoutConsumingTheTaskTick() {
        RilgarLift lift = lift(new TriangleMesh(List.of()));
        var old = lift.accepted();
        var empty = lift.propose(old, List.of(), List.of(), CLEAR);
        Vec3 center = old.pose().pivot();
        assertEquals(Result.UNAVAILABLE, lift.propose(old, List.of(), List.of(), area -> Optional.empty()).result());
        AABB deckEdit = new AABB(center.add(1, -.02, -.1), center.add(1.1, .1, .1));
        assertEquals(Result.BLOCKED, lift.propose(old, List.of(), List.of(), solid(deckEdit)).result());
        assertEquals(Result.BLOCKED, lift.propose(old, List.of(), List.of(), area -> Optional.of(
                new Live(List.of(), List.of(), List.of(actor(center.add(1, -.1, 0), false))))).result());

        var p = empty.after().pose();
        double yaw = (p.yaw() + old.pose().yaw()) * .5;
        var local = new Vec3(1.5 * Math.cos(yaw), 0, 1.5 * Math.sin(yaw));
        Actor rider = actor(old.pose().worldPoint(local), true);
        Vec3 end = p.worldPoint(local);
        double outsideChord = Math.max(rider.feet().x, end.x) + .3;
        double postX = (center.x + 1.8 + outsideChord) * .5;
        AABB post = new AABB(postX, center.y + 1.7, center.z, postX + .02, center.y + 1.75, center.z + .01);
        assertFalse(rider.body().minmax(rider.body().move(end.subtract(rider.feet()))).intersects(post));
        assertEquals(Result.UNSAFE, lift.propose(old, List.of(rider), List.of(ID), solid(post)).result());
        assertEquals(Result.UNSAFE, lift.propose(old, List.of(rider), List.of(ID), area -> Optional.of(
                new Live(List.of(), List.of(post), List.of()))).result());
        assertSame(old, lift.accepted());
        var retry = lift.propose(old, List.of(rider), List.of(ID), CLEAR);
        assertEquals(Result.ACCEPTED, retry.result());
        assertEquals(empty.after().task(), retry.after().task());
        assertTrue(lift.commit(retry));
        assertTrue(lift.propose(lift.accepted(), List.of(), List.of(), CLEAR).carries().isEmpty());
    }

    @Test
    void restartPreservesThePoseAndVelocityWithoutRestoringRiderOrConsumingAnObstructedTick() {
        TriangleMesh shaft = shaft(PLAZA.pose(.5f).pivot(), 1.5);
        RilgarLift original = lift(shaft);
        var old = original.accepted();
        var proposal = original.propose(old, List.of(), List.of(), CLEAR);
        assertTrue(original.commit(proposal));
        var saved = RilgarLiftLevel.saveState(original.accepted().task());
        var state = RilgarLiftLevel.readState(saved);
        var restored = new RilgarLift(PLAZA, DECK, state, shaft);
        assertEquals(original.accepted().pose(), restored.accepted().pose());
        assertEquals(Result.STALE, restored.propose(old, List.of(), List.of(), CLEAR).result());
        assertEquals(Result.UNAVAILABLE, restored.propose(restored.accepted(), List.of(), List.of(),
                area -> Optional.empty()).result());
        var next = restored.propose(restored.accepted(), List.of(), List.of(), CLEAR);
        assertEquals(original.propose(original.accepted(), List.of(), List.of(), CLEAR).after().task(), next.after().task());
        assertTrue(next.carries().isEmpty());
        saved.putString("Phase", "IDLE");
        assertThrows(IllegalArgumentException.class, () -> RilgarLiftLevel.readState(saved));
    }

    private static RilgarLift lift(TriangleMesh baked) {
        return new RilgarLift(PLAZA, DECK, MOVING, baked);
    }

    private static RilgarLift.Space solid(AABB box) {
        return area -> Optional.of(new Live(List.of(box), List.of(), List.of()));
    }

    private static Actor actor(Vec3 feet, boolean grounded) {
        return new Actor(ID, feet, new AABB(feet.x - .3, feet.y, feet.z - .3,
                feet.x + .3, feet.y + 1.8, feet.z + .3), grounded, grounded, false);
    }

    private static TriangleMesh shaft(Vec3 pivot, double x) {
        Vec3 a = pivot.add(x, -1, -3), b = pivot.add(x, 3, -3);
        Vec3 c = pivot.add(x, -1, 3), d = pivot.add(x, 3, 3);
        return new TriangleMesh(List.of(new Triangle(a, b, c), new Triangle(c, b, d)));
    }
}
