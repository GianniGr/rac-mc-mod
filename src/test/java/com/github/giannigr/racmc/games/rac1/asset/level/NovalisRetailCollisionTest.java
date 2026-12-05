package com.github.giannigr.racmc.games.rac1.asset.level;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisWaterVolume;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Opt-in aggregate, headless read of the owner's unmodified images. */
class NovalisRetailCollisionTest {
    private static final String EXPECTED_GEOMETRY =
            "27da02a2ddcbb41775aa544a412737cdf5742aa30af55a3d89fecdd5d285374e";

    @TempDir Path temp;

    @Test void ntsc() throws Exception {
        verify("RACMC_COLLISION_NTSC_ISO", Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test void pal() throws Exception {
        verify("RACMC_COLLISION_PAL_ISO", Rac1DiscRevision.PAL_V2_00);
    }

    private void verify(String variable, Rac1DiscRevision revision) throws Exception {
        String selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank(), variable + " not supplied");
        var validator = new Rac1DiscValidator();
        var profile = validator.catalog().profiles().stream().filter(p -> p.revision() == revision)
                .findFirst().orElseThrow();
        Path unused = temp.resolve("unused-media.properties");
        try (var media = new Rac1MediaManager(validator, unused)) {
            long start = System.nanoTime();
            // Same verified-handle admission as start(), without persisting the selection.
            var begin = Rac1MediaManager.class.getDeclaredMethod("begin", Path.class, boolean.class);
            begin.setAccessible(true);
            begin.invoke(media, Path.of(selection).toAbsolutePath().normalize(), false);
            long deadline = start + TimeUnit.MINUTES.toNanos(3);
            while (media.completedAttempts() == 0 && System.nanoTime() - deadline < 0) Thread.sleep(25);
            assertTrue(media.isReady(), "Full retail admission failed");
            assertEquals(profile.imageSize(), media.bytesRead());
            double verificationMillis = millisSince(start);
            try (var lease = media.lease(media.configuredPath().orElseThrow(), Rac1DiscIdentity.key(revision, profile))) {
                System.gc();
                long before = usedHeap();
                var pools = ManagementFactory.getMemoryPoolMXBeans().stream()
                        .filter(pool -> pool.getType() == MemoryType.HEAP).toList();
                pools.forEach(MemoryPoolMXBean::resetPeakUsage);
                start = System.nanoTime();
                var result = Rac1StaticCollision.load(lease, NovalisLevel.SOURCE_LEVEL_ID,
                        NovalisLevel.EXTERIOR_COLLISION);
                double importMillis = millisSince(start);
                long peakEstimate = pools.stream().mapToLong(pool -> pool.getPeakUsage().getUsed()).sum() - before;
                System.gc();
                long retainedEstimate = usedHeap() - before;
                System.out.printf(java.util.Locale.ROOT,
                        "%s verified=%.0fms cold-import=%.0fms peak-pool-delta~%.1fMiB retained~%.1fMiB%n"
                                + "L01 %s solid=%d water=%d bounds=%s types=%s%n",
                        revision.name(), verificationMillis, importMillis, peakEstimate / 1048576.0,
                        retainedEstimate / 1048576.0, result.geometrySha256(), result.mesh().size(),
                        result.waterFaces().size(), result.solidBounds().orElseThrow(),
                        new TreeMap<>(result.census().uniqueByType()));
                checkCensus(result);
                checkWitnesses(result);
                media.invalidateLeases();
                assertThrows(IOException.class, () -> Rac1StaticCollision.load(lease,
                        NovalisLevel.SOURCE_LEVEL_ID, NovalisLevel.EXTERIOR_COLLISION));
            }
        }
        assertFalse(Files.exists(unused));
    }

    private static void checkCensus(Rac1StaticCollision.Result result) {
        assertEquals(EXPECTED_GEOMETRY, result.geometrySha256());
        var counts = result.census();
        assertEquals(1_660_864, counts.blockBytes());
        assertEquals(14_067, counts.cells());
        assertEquals(113_730, counts.storedFaces());
        assertEquals(68_601, counts.quads());
        assertEquals(0, counts.degenerateSplits());
        assertEquals(0, counts.heroGroups());
        assertEquals(74_788, counts.uniqueByType().values().stream().mapToInt(Integer::intValue).sum());
        Map<Integer, Integer> surfaceIds = new TreeMap<>();
        counts.uniqueByType().forEach((type, count) -> surfaceIds.merge(type & 31, count, Integer::sum));
        assertEquals(Map.of(0, 931, 4, 974, 8, 11894, 9, 2304, 10, 3840, 12, 5903, 31, 48942), surfaceIds);
        assertEquals(73_857, result.mesh().size());
        assertEquals(result.mesh().size(), result.solidSurfaceTypes().size());
        assertEquals(931, result.waterFaces().size());
        assertTrue(result.waterFaces().stream().allMatch(face -> (face.surfaceType() & 31) == 0));
        assertTrue(result.solidSurfaceTypes().stream().noneMatch(type -> (type & 31) == 0));
    }

    private static void checkWitnesses(Rac1StaticCollision.Result result) {
        TriangleMesh solid = result.mesh();
        TriangleMesh water = new TriangleMesh(result.waterFaces().stream()
                .map(Rac1StaticCollision.WaterFace::triangle).toList());
        var liquid = new NovalisWaterVolume(result);
        height(solid, .5, .5, 68, 63, 65);
        height(solid, -12, 5, 65, 60, 62.750);
        height(solid, -12, 5, 65, 69, 67.507);
        height(solid, -12, 5, 80, 74, 78.457);
        height(solid, 28.602, 7.973, 70, 65, 67.066);
        height(solid, 28.602, 7.973, 75, 79, 77.194);
        height(solid, 89.5, -21.5, 87, 81, 84.147);
        height(solid, 89.5, -21.5, 92, 98, 95.961);
        height(solid, 32, -115, 55, 48, 51.173);
        height(solid, -88, -7, 52, 48, 50.059);
        height(solid, -88, -7, 52, 55, 53.495);
        height(solid, -50.148, -67.657, 53, 50, 51.500);
        height(solid, -50.148, -67.657, 53, 55, 53.914);
        assertTrue(solid.clip(new Vec3(49.5, 73.1, 6), new Vec3(49.5, 64.9, 6)).isEmpty(), "shaft opening");
        for (double[] wet : new double[][] {
                {9.852, 4.238, 65, 64, 64.632, 64.718},
                {-6.775, 33.870, 68, 58, 60.554, 65.785},
                {8, -29, 68, 43, 44.934, 49.200},
                {-65.148, -74.475, 52, 43, 45.007, 49.221}
        }) {
            height(solid, wet[0], wet[1], wet[2], wet[3], wet[4]);
            height(water, wet[0], wet[1], wet[2], wet[3], wet[5]);
            assertTrue(liquid.contains(new Vec3(wet[0], (wet[4] + wet[5]) * .5, wet[1])));
            assertFalse(liquid.contains(new Vec3(wet[0], wet[4] - .02, wet[1])));
            assertFalse(liquid.contains(new Vec3(wet[0], wet[5] + .02, wet[1])));
        }
        assertFalse(liquid.contains(new Vec3(.5, 65, .5)), "ship arrival is dry");
        assertFalse(liquid.contains(new Vec3(-50.148, 52, -67.657)), "separated tunnel is dry");
        var reservoir = new Vec3(90, 80.5, -23);
        assertTrue(liquid.contains(reservoir), "Waterworks reservoir water");
        var standing = new AABB(.2, 65.5, .2, .8, 67.3, .8);
        var support = solid.sweep(standing, new Vec3(0, -2, 0));
        assertFalse(support.embedded());
        assertTrue(support.contact().orElseThrow().normal().y > .7);

        var swim = new AABB(7.7, 50.2, -29.3, 8.3, 51.7, -28.7);
        var entry = solid.sweep(swim, new Vec3(0, -3, 0));
        assertFalse(entry.embedded(), "bridge water approach starts clear");
        assertTrue(entry.contact().isEmpty(), "water and absent bridge deck let the swim body descend");
        var bed = solid.sweep(swim, new Vec3(0, -8, 0));
        assertFalse(bed.embedded());
        var catchAtBed = bed.contact().orElseThrow();
        assertTrue(catchAtBed.normal().y > 0 && catchAtBed.fraction() > 3.0 / 8,
                "the full footprint contacts the basin below the water pass-through");

        var tunnel = new AABB(-50.448, 51.8, -67.957, -49.848, 53.3, -67.357);
        assertTrue(solid.overlaps(tunnel), "tight tunnel point clearance is not body clearance");
        int sideStops = 0;
        int clearSides = 0;
        int starts = 0;
        var directions = new Vec3[] {new Vec3(4, 0, 0), new Vec3(-4, 0, 0),
                new Vec3(0, 0, 4), new Vec3(0, 0, -4)};
        for (int x = -4; x <= 4; x++) {
            for (int z = -4; z <= 4; z++) {
                var nearby = tunnel.move(x * .25, 0, z * .25);
                if (solid.overlaps(nearby)) continue;
                starts++;
                for (Vec3 direction : directions) {
                    var sweep = solid.sweep(nearby, direction);
                    assertFalse(sweep.embedded());
                    if (sweep.contact().isPresent() && Math.abs(sweep.contact().orElseThrow().normal().y) < .5) {
                        sideStops++;
                    }
                    if (sweep.contact().isEmpty()) clearSides++;
                }
            }
        }
        assertTrue(sideStops > 0, "tight tunnel lateral wall");
        assertTrue(clearSides > 0, "tight tunnel has clear lateral paths within the witness grid");
        System.out.printf("P140 witnesses floors/undersides 13; bed/water pairs 4; shaft miss; "
                + "landed box; bridge water/bed sweep; tight tunnel clear starts=%d/81, "
                + "steep stops=%d clear exits=%d of %d sweeps%n", starts, sideStops, clearSides, starts * 4);
    }

    private static void height(TriangleMesh mesh, double x, double z, double from, double to, double expected) {
        var hit = mesh.clip(new Vec3(x, from, z), new Vec3(x, to, z)).orElseThrow(
                () -> new AssertionError("Missing height witness at x=" + x + " z=" + z + " Y=" + from + ".." + to));
        assertEquals(expected, hit.point().y, .002, "height at x=" + x + " z=" + z);
    }

    private static long usedHeap() {
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }

    private static double millisSince(long start) {
        return (System.nanoTime() - start) / 1e6;
    }
}
