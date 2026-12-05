package com.github.giannigr.racmc.levels.rac1.novalis.waterworks;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import java.util.List;
import java.util.Optional;
import java.util.function.LongPredicate;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Exact top faces in block units relative to the authored moving-art pivot. */
public final class WaterworksStoneSupport {
    private final TriangleMesh top;
    private final AABB bounds;

    public WaterworksStoneSupport(List<TriangleMesh.Triangle> topFaces) {
        top = new TriangleMesh(topFaces);
        bounds = topFaces.stream().map(face -> new AABB(face.a(), face.b()).minmax(new AABB(face.c(), face.c())))
                .reduce(AABB::minmax).orElseThrow();
    }

    public AABB boundsAt(Vec3 pivot) {
        return bounds.move(pivot);
    }

    public TriangleMesh.Placed at(Vec3 pivot) {
        return new TriangleMesh.Placed(top, pivot, boundsAt(pivot));
    }

    Optional<TriangleMesh.Placed> loadedAt(Vec3 pivot, AABB query, LongPredicate loaded) {
        if (pivot == null) return Optional.empty();
        var placed = at(pivot);
        return placed.near(query) && covered(placed.bounds(), loaded) ? Optional.of(placed) : Optional.empty();
    }

    private static boolean covered(AABB bounds, LongPredicate loaded) {
        int maxX = SectionPos.blockToSectionCoord(bounds.maxX);
        int maxZ = SectionPos.blockToSectionCoord(bounds.maxZ);
        for (int x = SectionPos.blockToSectionCoord(bounds.minX); x <= maxX; x++) {
            for (int z = SectionPos.blockToSectionCoord(bounds.minZ); z <= maxZ; z++) {
                if (!loaded.test(ChunkPos.asLong(x, z))) return false;
            }
        }
        return true;
    }

    public TriangleMesh.Sweep sweep(Vec3 pivot, AABB body, Vec3 step) {
        return at(pivot).sweep(body, step);
    }

    public Optional<TriangleMesh.RayHit> clip(Vec3 pivot, Vec3 from, Vec3 to) {
        return top.clip(from.subtract(pivot), to.subtract(pivot)).map(hit ->
                new TriangleMesh.RayHit(hit.triangleId(), hit.fraction(), hit.point().add(pivot), hit.normal()));
    }
}
