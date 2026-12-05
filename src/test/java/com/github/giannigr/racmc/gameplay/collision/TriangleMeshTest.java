package com.github.giannigr.racmc.gameplay.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntSupplier;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class TriangleMeshTest {
    @Test
    void continuousPlayerBoxAtWorldBorder() {
        Vec3 origin = new Vec3(29_999_900, -60, -29_999_900);
        TriangleMesh mesh = new TriangleMesh(floor(origin, 6));
        AABB box = new AABB(1, 100, 1, 1.6, 101.8, 1.6).move(origin);
        Vec3 drop = new Vec3(0, -250, 0);
        var hit = mesh.sweep(box, drop).contact().orElseThrow();
        assertEquals(.4, hit.fraction(), 1e-8);
        assertEquals(1, hit.normal().y, 1e-8);
        AABB landed = box.move(drop.scale(hit.fraction()));
        assertFalse(mesh.overlaps(landed));
        assertEquals(0, mesh.sweep(landed, drop).contact().orElseThrow().fraction(), 1e-8);
        assertTrue(mesh.sweep(landed, new Vec3(0, 5, 0)).contact().isEmpty());
        assertTrue(mesh.sweep(landed, new Vec3(3, 0, 0)).contact().isEmpty());
        assertTrue(mesh.overlaps(landed.move(0, -.01, 0)));
        assertTrue(mesh.slide(landed.move(0, -.01, 0), Vec3.ZERO).embedded());
    }

    @Test
    void edgeOnlyGrazeAndTriangleBoundsFalsePositiveDoNotBlock() {
        TriangleMesh mesh = new TriangleMesh(List.of(new TriangleMesh.Triangle(
                Vec3.ZERO, new Vec3(4, 0, 0), new Vec3(0, 0, 4))));
        AABB graze = new AABB(2, 1, 2, 3, 2, 3);
        Vec3 drop = new Vec3(0, -3, 0);
        assertEquals(List.of(0), mesh.nearby(graze.expandTowards(drop)).triangleIds());
        assertTrue(mesh.sweep(graze, drop).contact().isEmpty());
        assertFalse(mesh.overlaps(graze.move(0, -1.5, 0)));
        assertTrue(mesh.sweep(graze.move(-.01, 0, 0), drop).contact().isPresent());
        assertTrue(mesh.clip(new Vec3(3, 2, 3), new Vec3(3, -2, 3)).isEmpty());
    }

    @Test
    void walksOntoABakedStepOnlyWithClearanceAndSupport() {
        var faces = new ArrayList<>(floor(Vec3.ZERO, 2));
        var frontBottom = new Vec3(2, 0, 0);
        var frontTop = new Vec3(2, .375, 0);
        var backTop = new Vec3(2, .375, 2);
        faces.add(new TriangleMesh.Triangle(frontBottom, frontTop, backTop));
        faces.add(new TriangleMesh.Triangle(frontBottom, backTop, new Vec3(2, 0, 2)));
        var start = new AABB(.7, 0, .7, 1.3, 1.8, 1.3);
        var move = new Vec3(1.5, -.08, 0);
        var wallOnly = new TriangleMesh(faces);
        assertTrue(TriangleMovement.resolve(wallOnly, start, move, List.of(), true, .6).displacement().x < 1);
        faces.addAll(floor(frontTop, 2));
        var step = new TriangleMesh(faces);
        var climbed = TriangleMovement.resolve(step, start, move, List.of(), true, .6).displacement();
        assertEquals(1.5, climbed.x, 1e-8);
        assertEquals(.375, climbed.y, 1e-8);
        assertTrue(TriangleMovement.supported(step, start.move(climbed)));
        faces.addAll(floor(new Vec3(0, 2, 0), 4));
        var lowCeiling = new TriangleMesh(faces);
        assertTrue(TriangleMovement.resolve(lowCeiling, start, move, List.of(), true, .6).displacement().x < 1);
    }

    @Test
    void twoSidedSegmentEndpointsAndSharedEdge() {
        TriangleMesh mesh = new TriangleMesh(floor(Vec3.ZERO, 4));
        Vec3 shared = new Vec3(2, 0, 2);
        var fromBelow = mesh.clip(shared.add(0, -4, 0), shared).orElseThrow();
        assertEquals(0, fromBelow.triangleId());
        assertEquals(1, fromBelow.fraction());
        assertEquals(-1, fromBelow.normal().y);
        assertEquals(0, mesh.clip(shared, shared.add(0, 1, 0)).orElseThrow().fraction());
        assertTrue(mesh.clip(shared, shared).isEmpty());
        assertTrue(mesh.clip(shared, shared.add(1, 0, 1)).isEmpty());
    }

    @Test
    void cornerClipsBothWallsAndPreservesOpenAxis() {
        Vec3 corner = new Vec3(5, 0, 5);
        TriangleMesh mesh = new TriangleMesh(List.of(
                new TriangleMesh.Triangle(corner, new Vec3(5, 10, 5), new Vec3(5, 0, -5)),
                new TriangleMesh.Triangle(corner, new Vec3(-5, 0, 5), new Vec3(5, 10, 5))));
        AABB start = new AABB(1.7, 1, 1.7, 2.3, 2.8, 2.3);
        TriangleMesh.Slide slide = mesh.slide(start, new Vec3(7, 1, 7));
        assertFalse(slide.embedded());
        assertEquals(2, slide.contacts().size());
        AABB end = start;
        for (Vec3 step : slide.steps()) {
            end = end.move(step);
            assertFalse(mesh.overlaps(end));
        }
        assertEquals(5, end.maxX, 1e-7);
        assertEquals(5, end.maxZ, 1e-7);
        assertEquals(2, end.minY, 1e-7);
    }

    @Test
    void emptyAndMalformedGeometry() {
        TriangleMesh empty = new TriangleMesh(List.of());
        AABB box = new AABB(0, 0, 0, 1, 1, 1);
        Vec3 displacement = new Vec3(-5, .5, 4);
        assertFalse(empty.overlaps(box));
        assertEquals(List.of(displacement), empty.slide(box, displacement).steps());
        assertTrue(empty.clip(Vec3.ZERO, displacement).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> empty.overlaps(new AABB(Vec3.ZERO, Vec3.ZERO)));
        assertThrows(IllegalArgumentException.class, () -> new TriangleMesh(List.of(
                new TriangleMesh.Triangle(Vec3.ZERO, new Vec3(1, 1, 1), new Vec3(2, 2, 2)))));
        assertThrows(IllegalArgumentException.class, () -> new TriangleMesh(List.of(
                new TriangleMesh.Triangle(Vec3.ZERO, new Vec3(Double.NaN, 1, 1), new Vec3(2, 2, 2)))));
    }

    @Test
    void indexedCandidatesMatchLinearBoundsAndReportMeasuredWork() {
        int side = 128;
        List<TriangleMesh.Triangle> triangles = new ArrayList<>();
        for (int x = 0; x < side; x++) {
            for (int z = 0; z < side; z++) {
                triangles.addAll(floor(new Vec3(4 * x, 0, 4 * z), 3));
            }
        }
        long start = System.nanoTime();
        TriangleMesh mesh = new TriangleMesh(triangles);
        double buildMillis = (System.nanoTime() - start) / 1e6;
        List<AABB> bounds = triangles.stream().map(t -> new AABB(t.a(), t.b()).minmax(new AABB(t.a(), t.c()))).toList();
        List<AABB> queries = new ArrayList<>();
        int maxVisited = 0;
        int maxTested = 0;
        int candidates = 0;
        for (int i = 0; i < 192; i++) {
            double x = 4 * ((i * 13 + 19) % side);
            double z = 4 * ((i * 29 + i / side + 5) % side);
            AABB query = new AABB(x + 1, -1, z + 1, x + 1.6, 2, z + 1.6);
            queries.add(query);
            var actual = mesh.nearby(query);
            Set<Integer> expected = new HashSet<>();
            for (int id = 0; id < bounds.size(); id++) {
                if (meets(query, bounds.get(id))) {
                    expected.add(id);
                }
            }
            assertEquals(expected, new HashSet<>(actual.triangleIds()));
            assertEquals(2, actual.triangleIds().size());
            candidates += actual.triangleIds().size();
            maxVisited = Math.max(maxVisited, actual.nodesVisited());
            maxTested = Math.max(maxTested, actual.triangleBoundsTested());
        }
        assertTrue(maxTested <= 64, "Local BVH query inspected " + maxTested + " triangle bounds");
        var entirelyOutside = mesh.nearby(new AABB(-10, -1, -10, -2, 1, -2));
        assertTrue(entirelyOutside.triangleIds().isEmpty());
        assertEquals(1, entirelyOutside.nodesVisited());
        assertEquals(0, entirelyOutside.triangleBoundsTested());
        assertTrue(mesh.nearby(new AABB(3.2, -1, .5, 3.8, 1, 2.5)).triangleIds().isEmpty());
        var wholeMesh = mesh.nearby(new AABB(0, -1, 0, 4 * side, 1, 4 * side));
        assertEquals(mesh.size(), wholeMesh.triangleIds().size());
        assertEquals(mesh.size(), wholeMesh.triangleBoundsTested());

        double indexedNanos = medianNanosPerQuery(queries.size(), candidates, () -> {
            int hits = 0;
            for (AABB query : queries) {
                hits += mesh.nearby(query).triangleIds().size();
            }
            return hits;
        });
        double linearNanos = medianNanosPerQuery(queries.size(), candidates, () -> {
            int hits = 0;
            for (AABB query : queries) {
                for (AABB bound : bounds) {
                    if (meets(query, bound)) {
                        hits++;
                    }
                }
            }
            return hits;
        });
        double mixedNanos = medianNanosPerQuery(queries.size(), queries.size() * 3, () -> {
            int hits = 0;
            for (AABB query : queries) {
                AABB body = new AABB(query.minX, .5, query.minZ, query.maxX, 2.3, query.maxZ);
                Vec3 center = body.getCenter();
                if (mesh.sweep(body, new Vec3(0, -1, 0)).contact().isPresent()) hits++;
                if (mesh.clip(center, center.add(0, -3, 0)).isPresent()) hits++;
                if (mesh.overlaps(body.move(0, -1, 0))) hits++;
            }
            return hits;
        });
        System.out.printf(Locale.ROOT, "P137 LOOKUP triangles=%d queries=%d hits=%d maxNodes=%d maxBounds=%d "
                        + "linearBoundsPerQuery=%d buildMs=%.2f indexMedianNs=%.0f linearMedianNs=%.0f "
                        + "sweepRayOverlapMedianNsPerTriplet=%.0f%n",
                mesh.size(), queries.size(), candidates, maxVisited, maxTested, bounds.size(), buildMillis,
                indexedNanos, linearNanos, mixedNanos);
    }

    private static double medianNanosPerQuery(int count, int hits, IntSupplier workload) {
        for (int i = 0; i < 5; i++) {
            assertEquals(hits, workload.getAsInt());
        }
        long[] samples = new long[9];
        for (int i = 0; i < samples.length; i++) {
            long start = System.nanoTime();
            int actual = workload.getAsInt();
            samples[i] = System.nanoTime() - start;
            assertEquals(hits, actual);
        }
        Arrays.sort(samples);
        return (double) samples[samples.length / 2] / count;
    }

    private static boolean meets(AABB query, AABB bounds) {
        return query.minX <= bounds.maxX && query.maxX >= bounds.minX
                && query.minY <= bounds.maxY && query.maxY >= bounds.minY
                && query.minZ <= bounds.maxZ && query.maxZ >= bounds.minZ;
    }

    private static List<TriangleMesh.Triangle> floor(Vec3 a, int side) {
        Vec3 b = a.add(side, 0, 0);
        Vec3 c = a.add(side, 0, side);
        Vec3 d = a.add(0, 0, side);
        // Reverse the winding of the second triangle; the diagonal is shared either way.
        return List.of(new TriangleMesh.Triangle(a, b, c), new TriangleMesh.Triangle(a, d, c));
    }
}
