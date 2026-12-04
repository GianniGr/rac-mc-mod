package com.github.giannigr.racmc.novalis.traversal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.collision.TriangleMesh;
import com.github.giannigr.racmc.collision.TriangleMesh.Triangle;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class WallJumpControlTest {
    private static final NovalisWallJump.Face LEFT = new NovalisWallJump.Face(0, new Vec3(1, 0, 0));
    private static final NovalisWallJump.Face RIGHT = new NovalisWallJump.Face(1, new Vec3(-1, 0, 0));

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
    void onlyAdmitsNearbyBakedFacesOnAClearProbe() {
        Vec3 a = new Vec3(0, 0, -2), b = new Vec3(0, 3, -2);
        Vec3 c = new Vec3(0, 3, 2), d = new Vec3(0, 0, 2);
        var mesh = new TriangleMesh(List.of(new Triangle(a, b, c), new Triangle(a, c, d)));
        var body = new AABB(.001, .5, -.3, .601, 2.3, .3);
        var enrolled = List.of(new NovalisWallContact.Surface(LEFT, Set.of(0, 1)));
        assertEquals(LEFT, NovalisWallContact.find(mesh, body, enrolled, box -> true));
        assertNull(NovalisWallContact.find(mesh, body.move(.005, 0, 0), enrolled, box -> true));
        assertNull(NovalisWallContact.find(mesh, body, enrolled, box -> false));
        assertNull(NovalisWallContact.find(mesh, body, List.of(new NovalisWallContact.Surface(LEFT, Set.of(2))),
                box -> true));
        assertNull(NovalisWallContact.find(mesh, body.move(-.002, 0, 0), enrolled, box -> true),
                "An embedded box cannot establish airborne body contact");
    }

    @Test
    void traceReportsTheSameContactAndNativeRefusalWithoutRepeatingProbes() {
        Vec3 a = new Vec3(0, 0, -2), b = new Vec3(0, 3, -2);
        Vec3 c = new Vec3(0, 3, 2), d = new Vec3(0, 0, 2);
        var mesh = new TriangleMesh(List.of(new Triangle(a, b, c), new Triangle(a, c, d)));
        var body = new AABB(.001, .5, -.3, .601, 2.3, .3);
        var enrolled = List.of(new NovalisWallContact.Surface(LEFT, Set.of(0, 1)));
        var gates = new ArrayList<AABB>();
        var probes = new ArrayList<String>();
        assertEquals(NovalisWallContact.find(mesh, body, enrolled, box -> true),
                NovalisWallContact.find(mesh, body, enrolled, box -> gates.add(box),
                        (family, result) -> probes.add(family + ":" + result)));
        assertEquals(1, gates.size());
        assertEquals(1, probes.size());
        assertTrue(probes.getFirst().startsWith("0:triangle="));

        probes.clear();
        assertNull(NovalisWallContact.find(mesh, body, enrolled, box -> false,
                (family, result) -> probes.add(family + ":" + result)));
        assertEquals(List.of("0:unloaded or native/receiver blocked"), probes);
    }
}
