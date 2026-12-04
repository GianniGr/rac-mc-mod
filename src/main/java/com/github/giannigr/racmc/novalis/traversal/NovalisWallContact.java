package com.github.giannigr.racmc.novalis.traversal;

import com.github.giannigr.racmc.collision.TriangleMesh;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/** Revalidates body contact on the actual admitted mesh. A route can have many triangles per face. */
final class NovalisWallContact {
    // Tolerance for the movement clip and packet round-trip, not a forward wall sensor.
    private static final double CONTACT_DEPTH = .002;
    private static final double MIN_NORMAL_AGREEMENT = .95;

    record Surface(NovalisWallJump.Face face, Set<Integer> triangleIds) {
        Surface {
            triangleIds = Set.copyOf(triangleIds);
        }
    }

    private NovalisWallContact() {}

    static @Nullable NovalisWallJump.Face find(TriangleMesh mesh, AABB body, List<Surface> route,
                                                Predicate<AABB> nativeClearAndLoaded) {
        return find(mesh, body, route, nativeClearAndLoaded, null);
    }

    static @Nullable NovalisWallJump.Face find(TriangleMesh mesh, AABB body, List<Surface> route,
                                                Predicate<AABB> nativeClearAndLoaded,
                                                @Nullable BiConsumer<Integer, String> trace) {
        NovalisWallJump.Face result = null;
        double closest = 1;
        for (var surface : route) {
            var face = surface.face();
            var toward = face.inward().scale(-CONTACT_DEPTH);
            if (!nativeClearAndLoaded.test(body.expandTowards(toward))) {
                if (trace != null) trace.accept(face.id(), "unloaded or native/receiver blocked");
                continue;
            }
            var hit = mesh.sweep(body, toward).contact().orElse(null);
            if (trace != null) trace.accept(face.id(), hit == null ? "clear, no hit"
                    : "triangle=" + hit.triangleId() + " normal=" + hit.normal() + " fraction=" + hit.fraction());
            if (hit != null && hit.fraction() < closest && hit.normal().dot(face.inward()) >= MIN_NORMAL_AGREEMENT
                    && surface.triangleIds().contains(hit.triangleId())) {
                closest = hit.fraction();
                result = face;
            }
        }
        return result;
    }
}
