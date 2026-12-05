package com.github.giannigr.racmc.gameplay.traversal.walljump;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class WallJumpControlTest {
    private static final NovalisWallJump.Face LEFT = new NovalisWallJump.Face(0, new Vec3(1, 0, 0));
    private static final NovalisWallJump.Face RIGHT = new NovalisWallJump.Face(1, new Vec3(-1, 0, 0));
    private static final Vec3 WEST = new Vec3(-1, 0, 0);

    @Test
    void requiresFreshJumpOnEstablishedContactAndAnOpposingFaceForAnotherKick() {
        var jump = new NovalisWallJump();
        assertFalse(jump.input(LEFT, true, false, true));
        assertFalse(jump.input(LEFT, true, false, true));
        jump.input(null, false, false, true);
        assertFalse(jump.input(LEFT, true, false, true), "First contact cannot consume a buffered press");
        jump.input(LEFT, false, false, true);
        assertTrue(jump.input(LEFT, true, false, true));
        for (int step = 0; step < NovalisWallJump.WINDUP_STEPS; step++) {
            jump.step();
        }
        assertFalse(jump.input(RIGHT, true, false, true), "Held key cannot retrigger on the opposite wall");
        jump.input(LEFT, false, false, true);
        assertFalse(jump.input(LEFT, true, false, true), "Fresh press cannot reuse the takeoff face");
        var adjacent = new NovalisWallJump.Face(2, new Vec3(0, 0, 1));
        jump.input(adjacent, false, false, true);
        assertFalse(jump.input(adjacent, true, false, true), "A different triangle on a side wall is not opposing");
        jump.input(RIGHT, false, false, true);
        assertTrue(jump.input(RIGHT, true, false, true));
        assertFalse(jump.input(null, true, true, true));
        assertFalse(jump.active(), "Grounded support returns ownership to ordinary travel");
    }

    @Test
    void inhibitedInputClearsTheReleaseEvenWhenReenabledBeforeTheNextTick() {
        var session = new WallJumpTraversal.Session(null, 7);
        var jump = session.controller;
        jump.input(LEFT, false, false, true);
        assertFalse(session.offer(new WallJumpNetwork.Input(6, 0, false, true), 10));
        assertFalse(session.offer(new WallJumpNetwork.Input(7, 0, true, false), 10));
        assertTrue(session.offer(new WallJumpNetwork.Input(7, 0, false, false), 10));
        assertTrue(session.offer(new WallJumpNetwork.Input(7, 1, true, true), 10));
        assertFalse(session.offer(new WallJumpNetwork.Input(7, 1, false, true), 10));
        assertFalse(jump.input(LEFT, session.jump, false, true));
        jump.input(LEFT, false, false, true);
        assertTrue(jump.input(LEFT, true, false, true));
    }

    @Test
    void wallKickCanHandOffNearTheApexButNotDuringWindupOrFastAscent() {
        var jump = new NovalisWallJump();
        jump.input(LEFT, false, false, true);
        assertTrue(jump.input(LEFT, true, false, true));
        for (int step = 0; step < NovalisWallJump.WINDUP_STEPS; step++) {
            assertFalse(jump.canCatchLedge(jump.step()));
        }
        Vec3 movement = jump.step();
        assertTrue(movement.y > 0 && !jump.canCatchLedge(movement));
        while (!jump.canCatchLedge(movement)) {
            assertFalse(jump.canCatchLedge(movement));
            movement = jump.step();
        }
        assertTrue(movement.y > 0, "an otherwise eligible ledge can catch on the slow approach to the apex");
        assertFalse(jump.canCatchLedge(Vec3.ZERO));
        assertTrue(jump.canCatchLedge(movement));
        jump.handoffToLedge();
        assertFalse(jump.active());
        assertFalse(jump.chained());
        assertFalse(jump.canCatchLedge(movement));
    }

    @Test
    void inputCodecKeepsAnInhibitedKeyDistinctFromARelease() {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var inhibited = new WallJumpNetwork.Input(7, 0, false, false);
            var released = new WallJumpNetwork.Input(7, 1, false, true);
            WallJumpNetwork.Input.CODEC.encode(buffer, inhibited);
            WallJumpNetwork.Input.CODEC.encode(buffer, released);
            assertEquals(inhibited, WallJumpNetwork.Input.CODEC.decode(buffer));
            assertEquals(released, WallJumpNetwork.Input.CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void acceptsAnUnlistedTallWallButRefusesRangeFacingAndNonOriginalFaces() {
        var route = wall(300, 4, 1, 2);
        var body = new AABB(300.1, .5, -.3, 300.7, 2.3, .3);
        var contact = NovalisWallContact.find(route, route.mesh(), body, WEST, false, box -> true, null);
        assertEquals(LEFT.inward(), contact.inward());
        assertEquals(contact, route.face(contact.id()), "The wire ID reconstructs the same face and side");
        assertNull(NovalisWallContact.find(route, route.mesh(), body.move(.6, 0, 0), WEST, false, box -> true, null));
        assertNull(NovalisWallContact.find(route, route.mesh(), body, WEST.reverse(), false, box -> true, null));
        assertNull(NovalisWallContact.find(route, route.mesh(), body, WEST, false, box -> false, null));
        assertNull(NovalisWallContact.find(route, route.mesh(), body.move(-.2, 0, 0), WEST, false, box -> true, null),
                "An embedded box cannot establish airborne body contact");
        for (var rejected : List.of(wall(300, 2, 1, 2), wall(300, 4, 0x2a, 2), wall(300, 4, 12, 2),
                wall(300, 4, 1, 0))) {
            assertNull(NovalisWallContact.find(rejected, rejected.mesh(), body, WEST, false, box -> true, null));
        }
    }

    @Test
    void traceReportsTheSameContactAndNativeRefusalWithoutRepeatingProbes() {
        var route = wall(0, 4, 1, 2);
        var body = new AABB(.001, .5, -.3, .601, 2.3, .3);
        var gates = new ArrayList<AABB>();
        var probes = new ArrayList<String>();
        assertEquals(NovalisWallContact.find(route, route.mesh(), body, WEST, false, box -> true, null),
                NovalisWallContact.find(route, route.mesh(), body, WEST, false, box -> gates.add(box),
                        (family, result) -> probes.add(family + ":" + result)));
        assertEquals(1, gates.size());
        assertEquals(1, probes.size());
        assertTrue(probes.getFirst().contains(":triangle="));

        probes.clear();
        assertNull(NovalisWallContact.find(route, route.mesh(), body, WEST, false, box -> false,
                (family, result) -> probes.add(family + ":" + result)));
        assertEquals(List.of("-1:unloaded or native/receiver blocked"), probes);
    }

    @Test
    void translatedPanelKeepsItsWallIdAndUsesTheCurrentCollisionPosition() {
        var empty = route(new TriangleMesh(List.of()), List.of(), 0);
        var local = wall(0, 4, 31, 2).mesh();
        var route = new WallJumpRoutes.Route(empty.collision(), empty.competing(),
                List.of(new WallJumpRoutes.Mover(957, local, List.of(31, 31))));
        var body = new AABB(.1, .5, -.3, .7, 2.3, .3);
        var near = movingWall(0, 0);
        var far = movingWall(-1, 1);
        assertTrue(route.admits(near));
        var face = NovalisWallContact.find(route, route.mesh(), body, WEST, false, box -> true, List.of(near), null);
        assertNotNull(face);
        assertEquals(LEFT.inward(), face.inward());
        assertEquals(face, route.face(face.id()));
        assertNull(NovalisWallContact.find(route, route.mesh(), body, WEST, false, box -> true, List.of(far), null));
        assertEquals(face, NovalisWallContact.find(route, route.mesh(), body.move(-1, 0, 0), WEST, false,
                box -> true, List.of(far), null));
        assertNull(NovalisWallContact.find(route, route.mesh(), body, WEST, false, box -> false, List.of(near), null));
    }

    @Test
    void bakedObstructionStillWinsOverAMovingWallBehindIt() {
        var fixed = wall(.05, 4, 10, 2);
        var route = new WallJumpRoutes.Route(fixed.collision(), fixed.competing(),
                List.of(new WallJumpRoutes.Mover(957, wall(0, 4, 31, 2).mesh(), List.of(31, 31))));
        var body = new AABB(.1, .5, -.3, .7, 2.3, .3);
        assertNull(NovalisWallContact.find(route, fixed.mesh(), body, WEST, false,
                box -> true, List.of(movingWall(0, 0)), null));
    }

    @Test
    void anUnenrolledMovingFaceOnlyBlocksAnActualWallProbeHit() {
        var fixed = wall(0, 4, 31, 2);
        var body = new AABB(.25, .5, -.3, .85, 2.3, .3);
        var besideRay = new Triangle(new Vec3(.1, 2.4, .15), new Vec3(.1, 2.7, .15), new Vec3(.1, 2.5, .28));
        var offPath = new MovingTriangleViews.Surface(new MovingTriangleViews.Identity(13, 1, 0),
                new AABB(.1, 2.4, .15, .1, 2.7, .28), new TriangleMesh(List.of(besideRay)));
        assertNotNull(NovalisWallContact.find(fixed, fixed.mesh(), body, WEST, false, box -> true,
                List.of(offPath), null));
        assertNull(NovalisWallContact.find(fixed, fixed.mesh(), body, WEST, false, box -> true,
                List.of(movingWall(.1, 0)), null));
    }

    private static MovingTriangleViews.Surface movingWall(double x, int revision) {
        return new MovingTriangleViews.Surface(new MovingTriangleViews.Identity(957, 1, revision),
                new AABB(x, 0, -2, x, 4, 2), wall(x, 4, 31, 2).mesh());
    }

    @Test
    void probesOpposingBakedFacesOnEitherShaftAxisBeforeChaining() {
        // Model the axes of the two retained Kerwan witnesses without assuming their clearance or fit.
        for (var axis : List.of(new Vec3(0, 0, 1), new Vec3(1, 0, 0))) {
            var across = new Vec3(axis.z, 0, -axis.x);
            var triangles = new ArrayList<Triangle>();
            for (double offset : new double[] {-1, 1}) {
                var base = axis.scale(offset);
                var a = base.subtract(across);
                var b = a.add(0, 4, 0);
                var c = b.add(across.scale(2));
                var d = a.add(across.scale(2));
                triangles.add(new Triangle(a, b, c));
                triangles.add(new Triangle(a, c, d));
            }
            var route = route(new TriangleMesh(triangles), List.of(1, 1, 1, 1), 4);
            var body = new AABB(-.3, .5, -.3, .3, 2.3, .3);
            var first = NovalisWallContact.find(route, route.mesh(), body.move(axis.scale(-.55)), axis.reverse(),
                    false, box -> true, null);
            assertNotNull(first);
            assertEquals(1, axis.dot(first.inward()));
            var jump = new NovalisWallJump(.75);
            assertFalse(jump.input(first, false, false, true));
            assertTrue(jump.input(first, true, false, true));
            for (int step = 0; step < NovalisWallJump.WINDUP_STEPS; step++) jump.step();
            var second = NovalisWallContact.find(route, route.mesh(), body.move(axis.scale(.55)), axis,
                    true, box -> true, null);
            assertNotNull(second);
            assertEquals(-1, first.inward().dot(second.inward()));
            assertFalse(jump.input(second, true, false, true));
            assertFalse(jump.input(second, false, false, true));
            assertTrue(jump.input(second, true, false, true));
        }
    }

    private static WallJumpRoutes.Route wall(double x, double height, int type, int bakedCount) {
        Vec3 a = new Vec3(x, 0, -2), b = new Vec3(x, height, -2);
        Vec3 c = new Vec3(x, height, 2), d = new Vec3(x, 0, 2);
        var mesh = new TriangleMesh(List.of(new Triangle(a, b, c), new Triangle(a, c, d)));
        return route(mesh, List.of(type, type), bakedCount);
    }

    private static WallJumpRoutes.Route route(TriangleMesh mesh, List<Integer> types, int bakedCount) {
        var collision = new Rac1StaticCollision.Result(mesh, types, List.of(), List.of(),
                Optional.empty(), "", new Rac1StaticCollision.Census(0, 0, 0, 0, 0, 0, Map.of()), bakedCount, .75);
        return new WallJumpRoutes.Route(collision, player -> false);
    }
}
