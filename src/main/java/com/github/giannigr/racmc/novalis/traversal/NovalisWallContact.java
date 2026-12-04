package com.github.giannigr.racmc.novalis.traversal;

import com.github.giannigr.racmc.collision.TriangleMesh;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** A forward body probe and two height samples on the verified Original collision. */
final class NovalisWallContact {
    private static final double MIN_FACING = Math.cos(Math.toRadians(50));

    private NovalisWallContact() {}

    static @Nullable NovalisWallJump.Face find(WallJumpRoutes.Route route, TriangleMesh current, AABB body,
            Vec3 facing, boolean chained, Predicate<AABB> nativeClearAndLoaded,
            @Nullable BiConsumer<Integer, String> trace) {
        double scale = route.collision().blocksPerSourceUnit();
        double reach = (chained ? .95 : .72) * scale;
        double lower = body.minY + .3 * scale;
        double upper = body.minY + (chained ? 1.7 : 3.0) * scale;
        Vec3 toward = facing.scale(reach);
        if (!nativeClearAndLoaded.test(body.expandTowards(toward).expandTowards(0, Math.max(0, upper - body.maxY), 0))) {
            if (trace != null) trace.accept(-1, "unloaded or native/receiver blocked");
            return null;
        }
        var hit = current.sweep(body, toward).contact().orElse(null);
        if (hit == null) {
            if (trace != null) trace.accept(-1, "clear, no hit");
            return null;
        }
        var face = faceToward(route, hit.triangleId(), facing);
        if (trace != null) trace.accept(hit.triangleId(), "triangle=" + hit.triangleId()
                + " normal=" + hit.normal() + " fraction=" + hit.fraction());
        if (face == null || hit.normal().dot(face.inward()) < MIN_FACING) return null;

        var center = body.getCenter();
        double front = (Math.abs(facing.x) * body.getXsize() + Math.abs(facing.z) * body.getZsize()) / 2;
        Vec3 ray = facing.scale(front + reach);
        return alignedHit(route, current, new Vec3(center.x, lower, center.z), ray, face)
                && alignedHit(route, current, new Vec3(center.x, upper, center.z), ray, face) ? face : null;
    }

    private static boolean alignedHit(WallJumpRoutes.Route route, TriangleMesh current, Vec3 origin, Vec3 ray,
                                      NovalisWallJump.Face primary) {
        var hit = current.clip(origin, origin.add(ray)).orElse(null);
        var face = hit == null ? null : faceToward(route, hit.triangleId(), ray.normalize());
        return face != null && face.inward().dot(primary.inward()) >= .95;
    }

    private static @Nullable NovalisWallJump.Face faceToward(WallJumpRoutes.Route route, int triangle, Vec3 facing) {
        var face = route.face(triangle * 2);
        if (face == null) return null;
        double dot = face.inward().dot(facing);
        if (Math.abs(dot) < MIN_FACING) return null;
        return dot < 0 ? face : route.face(triangle * 2 + 1);
    }
}
