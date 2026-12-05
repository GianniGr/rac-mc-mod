package com.github.giannigr.racmc.gameplay.traversal.walljump;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionMedia.Prepared;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionWorld;
import java.util.IdentityHashMap;
import java.util.List;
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

/** The player move uses typed collision already admitted for this level instance. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class WallJumpRoutes {
    private static final int MOVER_TRIANGLE_BASE = 1 << 20;
    private static final int MOVER_TRIANGLE_STRIDE = 1024;

    public record Mover(int placement, TriangleMesh hull, List<Integer> surfaceTypes) {
        public Mover {
            surfaceTypes = List.copyOf(surfaceTypes);
            if (placement < 0 || placement > 8191 || hull.size() > MOVER_TRIANGLE_STRIDE
                    || hull.size() != surfaceTypes.size()) {
                throw new IllegalArgumentException("Invalid authored wall mover");
            }
        }
    }

    record Route(Rac1StaticCollision.Result collision, Predicate<Player> competing, List<Mover> movers) {
        Route(Rac1StaticCollision.Result collision, Predicate<Player> competing) {
            this(collision, competing, List.of());
        }

        TriangleMesh mesh() { return collision.mesh(); }

        boolean admits(MovingTriangleViews.Surface surface) {
            return movers.stream().anyMatch(mover -> mover.placement() == surface.identity().placement());
        }

        int moverTriangle(MovingTriangleViews.Surface surface, int localTriangle) {
            return admits(surface)
                    ? MOVER_TRIANGLE_BASE + surface.identity().placement() * MOVER_TRIANGLE_STRIDE + localTriangle
                    : -1;
        }

        @Nullable NovalisWallJump.Face face(int id) {
            if (id < 0) return null;
            int triangleId = id >>> 1;
            if (triangleId < collision.bakedSolidCount()) {
                return typedFace(id, mesh().triangle(triangleId), collision.solidSurfaceTypes().get(triangleId));
            }
            if (triangleId < MOVER_TRIANGLE_BASE) return null;
            int moverIndex = (triangleId - MOVER_TRIANGLE_BASE) / MOVER_TRIANGLE_STRIDE;
            int local = (triangleId - MOVER_TRIANGLE_BASE) % MOVER_TRIANGLE_STRIDE;
            for (var mover : movers) {
                if (mover.placement() == moverIndex && local < mover.hull().size()) {
                    return typedFace(id, mover.hull().triangle(local), mover.surfaceTypes().get(local));
                }
            }
            return null;
        }

        private static @Nullable NovalisWallJump.Face typedFace(int id, TriangleMesh.Triangle triangle, int type) {
            int surface = type & 31;
            if (surface == 10 || surface == 12) return null;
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
        attach(level, collision, competing, List.of());
    }

    public static synchronized void attach(Level level, Rac1StaticCollision.Result collision,
                                           Predicate<Player> competing, List<Mover> movers) {
        if (LevelTriangleMeshes.baked(level) != collision.mesh()) {
            throw new IllegalArgumentException("Wall jump requires the level's admitted baked collision");
        }
        if (ROUTES.putIfAbsent(level, new Route(collision,
                Objects.requireNonNull(competing), List.copyOf(movers))) != null) {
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
