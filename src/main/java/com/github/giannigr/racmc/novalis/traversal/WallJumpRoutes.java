package com.github.giannigr.racmc.novalis.traversal;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.collision.TriangleMesh;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

/** Level-owned enrollment of exact triangle IDs on the collision mesh already admitted for this instance. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class WallJumpRoutes {
    public record Face(int id, Vec3 inward, Set<Integer> triangles) {
        public Face {
            triangles = Set.copyOf(triangles);
            if (id < 0 || id > 255 || inward.y != 0 || !Double.isFinite(inward.lengthSqr())
                    || Math.abs(inward.lengthSqr() - 1) > 1e-5 || triangles.isEmpty()) {
                throw new IllegalArgumentException("Invalid wall-jump face");
            }
        }
    }

    record Route(TriangleMesh mesh, int sourceLevel, AABB area, List<NovalisWallContact.Surface> surfaces,
                 Predicate<Player> competing) {
        @Nullable NovalisWallJump.Face face(int id) {
            for (var surface : surfaces) if (surface.face().id() == id) return surface.face();
            return null;
        }
    }

    private static final Map<Level, Route> ROUTES = new IdentityHashMap<>();

    private WallJumpRoutes() {}

    /**
     * Called on both logical sides after attachment of the final admitted mesh. The competing
     * predicate is level-owned (for example an active cable); it must support players on either side.
     * Enroll only measured complete authored routes.
     */
    public static synchronized void attach(Level level, TriangleMesh admittedMesh, int sourceLevel, AABB area,
                                           List<Face> faces, Predicate<Player> competing) {
        if (LevelTriangleMeshes.get(level).orElse(null) != admittedMesh || sourceLevel < 0 || sourceLevel >= 19
                || !Double.isFinite(area.getSize()) || area.getXsize() <= 0 || area.getYsize() <= 0
                || area.getZsize() <= 0 || faces.size() < 2
                || faces.stream().map(Face::id).distinct().count() != faces.size()
                || faces.stream().flatMap(face -> face.triangles().stream()).anyMatch(id -> id < 0 || id >= admittedMesh.size())
                || faces.stream().flatMap(face -> face.triangles().stream()).distinct().count()
                        != faces.stream().mapToLong(face -> face.triangles().size()).sum()) {
            throw new IllegalArgumentException("Invalid or unadmitted wall-jump route");
        }
        var surfaces = faces.stream().map(face -> new NovalisWallContact.Surface(
                new NovalisWallJump.Face(face.id(), face.inward()), face.triangles())).toList();
        if (ROUTES.putIfAbsent(level, new Route(admittedMesh, sourceLevel, area, surfaces,
                Objects.requireNonNull(competing))) != null) {
            throw new IllegalStateException("Wall-jump route already attached");
        }
    }

    static synchronized @Nullable Route get(Level level) {
        var route = ROUTES.get(level);
        return route != null && LevelTriangleMeshes.get(level).orElse(null) == route.mesh() ? route : null;
    }

    @SubscribeEvent
    private static synchronized void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level) ROUTES.remove(level);
    }
}
