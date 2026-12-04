package com.github.giannigr.racmc.novalis.traversal;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.collision.TriangleMesh;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionMedia.Prepared;
import com.github.giannigr.racmc.novalis.collision.NovalisCollisionWorld;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

/** The player move uses only the baked, typed collision already admitted for this level instance. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class WallJumpRoutes {
    record Route(Rac1StaticCollision.Result collision, Predicate<Player> competing) {
        TriangleMesh mesh() { return collision.mesh(); }

        @Nullable NovalisWallJump.Face face(int id) {
            if (id < 0) return null;
            int triangleId = id >>> 1;
            if (triangleId >= collision.bakedSolidCount()) return null;
            int surface = collision.solidSurfaceTypes().get(triangleId) & 31;
            if (surface == 10 || surface == 12) return null;
            var triangle = mesh().triangle(triangleId);
            Vec3 normal = triangle.b().subtract(triangle.a()).cross(triangle.c().subtract(triangle.a())).normalize();
            if (Math.abs(normal.y) > Math.cos(Math.toRadians(75))) return null;
            Vec3 horizontal = new Vec3(normal.x, 0, normal.z).normalize();
            if (horizontal.lengthSqr() == 0) return null;
            // Both sides of the baked triangle are solid; the low bit records the contacted side.
            return new NovalisWallJump.Face(id, (id & 1) == 0 ? horizontal : horizontal.reverse());
        }
    }

    private static final Map<Level, Route> ROUTES = new IdentityHashMap<>();

    private WallJumpRoutes() {}

    /** Called on both logical sides after verified Original collision attachment. */
    public static synchronized void attach(Level level, Rac1StaticCollision.Result collision,
                                           Predicate<Player> competing) {
        if (LevelTriangleMeshes.baked(level) != collision.mesh()) {
            throw new IllegalArgumentException("Wall jump requires the level's admitted baked collision");
        }
        if (ROUTES.putIfAbsent(level, new Route(collision,
                Objects.requireNonNull(competing))) != null) {
            throw new IllegalStateException("Wall jump already attached");
        }
    }

    static synchronized @Nullable Route get(Level level) {
        var route = ROUTES.get(level);
        if (route == null) return null;
        if (level instanceof ServerLevel server) {
            return NovalisCollisionWorld.activeOriginal(server).map(Prepared::collision).orElse(null) == route.collision()
                    ? route : null;
        }
        return LevelTriangleMeshes.baked(level) == route.mesh() ? route : null;
    }

    @SubscribeEvent
    private static synchronized void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level) ROUTES.remove(level);
    }
}
