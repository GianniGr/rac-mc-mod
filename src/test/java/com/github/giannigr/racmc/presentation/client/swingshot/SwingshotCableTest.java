package com.github.giannigr.racmc.presentation.client.swingshot;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SwingshotCableTest {
    @Test void worldStripEndsAtTheHeldJointAndHookAndFailsClosedNearGeometry() {
        Vec3 held = new Vec3(6, 8, 4);
        Vec3 hook = new Vec3(6, 8, 7);
        Vec3 viewer = new Vec3(4, 9, 6);
        var strip = SwingshotCable.strip(held, hook, viewer, 0, false, box -> true);
        assertEquals(16, strip.size());
        assertEquals(held, strip.getFirst().low().lerp(strip.getFirst().high(), .5));
        assertEquals(hook, strip.getLast().low().lerp(strip.getLast().high(), .5));
        assertEquals(.1, strip.getFirst().low().distanceTo(strip.getFirst().high()), 1e-8);
        var obstruction = new AABB(5.5, 7.5, 5, 6.5, 8.5, 5.1);
        assertTrue(SwingshotCable.strip(held, hook, viewer, 0, false, box -> !box.intersects(obstruction)).isEmpty());
        assertTrue(SwingshotCable.strip(held, held, viewer, 0, false, box -> true).isEmpty());
        assertTrue(SwingshotCable.strip(held, hook.scale(100), viewer, 0, false, box -> true).isEmpty());
    }

    @Test void firstPersonSocketKeepsTheExactScreenPositionAcrossDifferentProjections() {
        var hand = new Matrix4f().perspective(1f, 16f / 9, .05f, 128);
        var world = new Matrix4f().perspective(1.7f, 16f / 9, .05f, 128);
        var point = new Vector3f(.28f, -.34f, -.7f);
        var camera = new Vec3(10, 5, 6);
        var forward = new Vec3(0, 0, -1);
        var realOrigin = camera.add(.2, -.2, -.4);
        var result = SwingshotCable.firstPersonJoint(hand, new Matrix4f(world).invert(), point,
                camera, forward, realOrigin);
        assertNotNull(result);
        Vec3 relative = result.subtract(camera);
        var onScreen = world.transformProject(new Vector3f((float) relative.x, (float) relative.y, (float) relative.z));
        var inHand = hand.transformProject(new Vector3f(point));
        assertEquals(inHand.x, onScreen.x, 1e-6);
        assertEquals(inHand.y, onScreen.y, 1e-6);
        assertEquals(.7, relative.dot(forward), 1e-6);
        // A pitch-independent native origin can lie behind the camera plane on a steep look.
        // The real rendered socket still projects correctly, as long as it is near that origin.
        assertNotNull(SwingshotCable.firstPersonJoint(hand, new Matrix4f(world).invert(), point,
                camera, forward, camera.add(0, -.5, .15)));
        assertNull(SwingshotCable.firstPersonJoint(hand, new Matrix4f(world).invert(), point,
                camera, forward, camera.add(4, 0, 0)));
    }
}
