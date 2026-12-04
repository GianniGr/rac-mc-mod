package com.github.giannigr.racmc.novalis.traversal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.collision.TriangleMesh;
import com.github.giannigr.racmc.collision.TriangleMesh.Triangle;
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

    private static WallJumpRoutes.Route wall(double x, double height, int type, int bakedCount) {
        Vec3 a = new Vec3(x, 0, -2), b = new Vec3(x, height, -2);
        Vec3 c = new Vec3(x, height, 2), d = new Vec3(x, 0, 2);
        var mesh = new TriangleMesh(List.of(new Triangle(a, b, c), new Triangle(a, c, d)));
        var collision = new Rac1StaticCollision.Result(mesh, List.of(type, type), List.of(), List.of(),
                Optional.empty(), "", new Rac1StaticCollision.Census(0, 0, 0, 0, 0, 0, Map.of()), bakedCount, .75);
        return new WallJumpRoutes.Route(collision, player -> false);
    }
}
