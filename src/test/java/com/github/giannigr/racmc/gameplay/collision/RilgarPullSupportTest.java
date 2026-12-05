package com.github.giannigr.racmc.gameplay.collision;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.junit.jupiter.api.Test;

final class RilgarPullSupportTest {
    @Test
    void onlyAnAvailableAndUnsupportedRilgarViewSelectsTheAirbornePull() throws Exception {
        var levelType = Class.forName(TriangleClientMovementTest.class.getName() + "$ProbeLevel");
        var allocate = TriangleClientMovementTest.class.getDeclaredMethod("allocate", Class.class);
        allocate.setAccessible(true);
        var level = (ClientLevel) allocate.invoke(null, levelType);
        var ready = levelType.getDeclaredField("collisionChunksReady");
        ready.setAccessible(true);
        ready.setBoolean(level, true);
        var method = Class.forName("com.github.giannigr.racmc.gameplay.swingshot.SwingshotSpace")
                .getDeclaredMethod("aboveAcceptedTerrain", Level.class, AABB.class, double.class);
        method.setAccessible(true);

        var body = new AABB(1, 2, 1, 1.6, 3.8, 1.6);
        var face = new TriangleMesh.Triangle(new Vec3(0, 1, 0), new Vec3(0, 1, 4), new Vec3(4, 1, 0));
        var deck = new TriangleMesh(List.of(face));
        var key = new MovingTriangleViews.Identity(1324, 1, 2);
        var bounds = new AABB(0, 1, 0, 4, 1, 4);
        var surface = new AtomicReference<>(new MovingTriangleViews.Surface(key, bounds, deck));
        LevelTriangleMeshes.register(level, new TriangleMesh(List.of()));
        try {
            assertTrue((boolean) method.invoke(null, level, body, 2d));
            MovingTriangleViews.attach(level, () -> List.of(surface.get()));
            assertFalse((boolean) method.invoke(null, level, body, 2d));
            assertTrue((boolean) method.invoke(null, level, body, .5d));
            ready.setBoolean(level, false);
            assertFalse((boolean) method.invoke(null, level, body, 2d));
            ready.setBoolean(level, true);
            surface.set(new MovingTriangleViews.Surface(key, bounds, null));
            assertFalse((boolean) method.invoke(null, level, body, 2d));
        } finally {
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
    }
}
