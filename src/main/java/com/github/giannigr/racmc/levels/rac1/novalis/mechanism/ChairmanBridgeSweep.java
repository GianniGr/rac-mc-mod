package com.github.giannigr.racmc.levels.rac1.novalis.mechanism;

import com.github.giannigr.racmc.games.rac1.asset.level.NovalisChairmanBridgeMedia.Geometry;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Fail-closed swept surface tests against unchanged level geometry, edits and bodies. */
final class ChairmanBridgeSweep {
    private static final double EPSILON = 1e-7;
    private static final double FOOT_CONTACT = .02;
    private static final double MAX_BLOCK_VIEW_SPAN = 16;
    private static final int MAX_SUBDIVISIONS = 5;

    private ChairmanBridgeSweep() {}

    static boolean clear(ServerLevel level, TriangleMesh terrain, Geometry geometry, double oldRaise, double newRaise) {
        var mid = geometry.frame((oldRaise + newRaise) * .5);
        double padding = geometry.midpointPadding(oldRaise, newRaise) + EPSILON;
        var area = mid.faces().stream().map(ChairmanBridgeSweep::bounds).reduce(AABB::minmax).orElseThrow()
                .inflate(padding + FOOT_CONTACT);
        var obstacles = new ArrayList<AABB>();
        for (AABB view : blockViews(area)) {
            var blocks = NovalisTerrainSupport.loadedBlocks(level, view);
            if (blocks == null || NovalisTerrainSupport.requiredChunks(view).stream()
                    .anyMatch(chunk -> !level.areEntitiesLoaded(chunk.toLong()))) return false;
            for (var shape : blocks.getBlockCollisions(null, view)) obstacles.addAll(shape.toAabbs());
        }
        for (Entity actor : level.getEntities((Entity) null, area, e -> e.isAlive() && !e.isSpectator() && !e.noPhysics)) {
            // Hold while occupied instead of moving a body with an unverified rotating carry.
            obstacles.add(actor.getBoundingBox().expandTowards(0, -FOOT_CONTACT, 0));
        }
        return clear(terrain, geometry, obstacles, oldRaise, newRaise, 0);
    }

    static List<AABB> blockViews(AABB area) {
        if (area.getZsize() <= MAX_BLOCK_VIEW_SPAN) return List.of(area);
        // The authored pair spans north/south. Overlap the views at the seam and use
        // each view's native shape halo; keep the returned collision boxes unclipped.
        double middle = area.getCenter().z;
        return List.of(
                new AABB(area.minX, area.minY, area.minZ, area.maxX, area.maxY, middle + .5),
                new AABB(area.minX, area.minY, middle - .5, area.maxX, area.maxY, area.maxZ));
    }

    static boolean clear(TriangleMesh terrain, Geometry geometry, List<AABB> obstacles,
                         double oldRaise, double newRaise, int depth) {
        double middle = (oldRaise + newRaise) * .5;
        double padding = geometry.midpointPadding(oldRaise, newRaise) + EPSILON;
        for (var face : geometry.frame(middle).faces()) {
            if (uncertain(terrain, face, obstacles, padding)) {
                // Each point remains within padding of its midpoint position; a
                // separated axis proves this whole interval clear, not just its ends.
                return depth < MAX_SUBDIVISIONS
                        && clear(terrain, geometry, obstacles, oldRaise, middle, depth + 1)
                        && clear(terrain, geometry, obstacles, middle, newRaise, depth + 1);
            }
        }
        return true;
    }

    private static boolean uncertain(TriangleMesh terrain, Triangle face, List<AABB> obstacles, double padding) {
        var area = bounds(face).inflate(padding);
        TriangleMesh single = null;
        for (AABB obstacle : obstacles) {
            if (!area.intersects(obstacle)) continue;
            if (single == null) single = new TriangleMesh(List.of(face));
            if (single.overlaps(obstacle.inflate(padding))) return true;
        }
        for (int id : terrain.nearby(area).triangleIds()) {
            if (!separated(face, terrain.triangle(id), padding)) return true;
        }
        return false;
    }

    private static boolean separated(Triangle a, Triangle b, double padding) {
        Vec3[] ae = edges(a), be = edges(b);
        Vec3 an = ae[0].cross(ae[1]), bn = be[0].cross(be[1]);
        if (separates(a, b, an, padding) || separates(a, b, bn, padding)) return true;
        for (Vec3 edge : ae) {
            // In-plane axes also settle separated coplanar triangles.
            if (separates(a, b, an.cross(edge), padding)) return true;
            for (Vec3 other : be) {
                if (separates(a, b, edge.cross(other), padding)) return true;
            }
        }
        for (Vec3 edge : be) {
            if (separates(a, b, bn.cross(edge), padding)) return true;
        }
        return false;
    }

    private static boolean separates(Triangle a, Triangle b, Vec3 axis, double padding) {
        double len = axis.length();
        if (len <= EPSILON) return false;
        double aa = axis.dot(a.a()), ab = axis.dot(a.b()), ac = axis.dot(a.c());
        double ba = axis.dot(b.a()), bb = axis.dot(b.b()), bc = axis.dot(b.c());
        double margin = padding * len;
        return Math.max(aa, Math.max(ab, ac)) + margin < Math.min(ba, Math.min(bb, bc))
                || Math.max(ba, Math.max(bb, bc)) + margin < Math.min(aa, Math.min(ab, ac));
    }

    private static Vec3[] edges(Triangle t) {
        return new Vec3[] {t.b().subtract(t.a()), t.c().subtract(t.b()), t.a().subtract(t.c())};
    }

    private static AABB bounds(Triangle face) {
        return new AABB(face.a(), face.b()).minmax(new AABB(face.c(), face.c()));
    }
}
