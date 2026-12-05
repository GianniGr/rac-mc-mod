package com.github.giannigr.racmc.levels.rac1.novalis.waterworks;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.asset.level.NovalisWaterworksMedia;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.gameplay.mechanism.MechanismBox;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionMedia;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** Explicit serial media gate. Prepares the production profile; never attaches it to a world. */
class WaterworksStoneMediaCheck {
    private static final String V2_DIGEST = "27da02a2ddcbb41775aa544a412737cdf5742aa30af55a3d89fecdd5d285374e";
    private static final List<Vec3> OUTER = List.of(new Vec3(1.25, 0, -1), new Vec3(-1.25, 0, 0), new Vec3(1.25, 0, 0));
    private static final List<Double> SETTLED_HEIGHTS = List.of(68.753834, 69.504425, 70.254601);
    // Retained source survey: 43 enters the lower chute at the approach before the stones;
    // 44 starts inside it. Include both authored exhausts beyond the old coordinate trim.
    private static final List<ChuteTrim> CHUTE = List.of(new ChuteTrim(43, 192, 236), new ChuteTrim(44, 0, 21));
    @TempDir Path temp;

    private record ChuteTrim(int route, int from, int end) {}
    private record ChuteWitness(AABB body, Vec3 step) {}

    @Test
    void productionFallAndSaveMathOffMedia() {
        var stones = List.of(new WaterworksStones.Stone(711, new Vec3(26, 83, 8), 45),
                new WaterworksStones.Stone(712, new Vec3(28, 84, 12), 60),
                new WaterworksStones.Stone(713, new Vec3(30, 85, 12), 73));
        for (int i = 0; i < stones.size(); i++) assertEquals(24, fallDrops(stones.get(i), 16 + i * 5, 38 + i * 5).size());
        checkPersistence(stones);
    }

    @Test
    @Timeout(value = 6, unit = TimeUnit.MINUTES)
    void compareExactNtScAndPalTopsAndAttachedSupport() throws Exception {
        assumeTrue("1".equals(System.getenv("RACMC_P152_STONE_GATE")), "Serial stone gate was not requested");
        long start = System.nanoTime();
        Path ntsc = requestedPath("RACMC_P152_STONE_NTSC_ISO");
        Path pal = requestedPath("RACMC_P152_STONE_PAL_ISO");
        assertNotEquals(ntsc.toRealPath(), pal.toRealPath(), "The two claimed paths must be distinct");
        var first = check(ntsc, Rac1DiscRevision.NTSC_U_V1_00);
        var second = check(pal, Rac1DiscRevision.PAL_V2_00);
        assertEquals(first.ready().stones(), second.ready().stones());
        assertEquals(first.ready().route().paths(), second.ready().route().paths());
        assertEquals(first.tops(), second.tops(), "Cross-edition top face and pivot-local geometry");
        assertEquals(NovalisWaterworksMedia.stoneSupportDigest(first), NovalisWaterworksMedia.stoneSupportDigest(second));
        System.out.printf("P152 STONE GATE PASS both editions, identical candidate tops, %.2fs total%n", seconds(start));
    }

    @Test
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    void verifyNtscOnly() throws Exception {
        assumeTrue("1".equals(System.getenv("RACMC_P152_STONE_GATE")), "Serial stone gate was not requested");
        check(requestedPath("RACMC_P152_STONE_NTSC_ISO"), Rac1DiscRevision.NTSC_U_V1_00);
    }

    @Test
    @Timeout(value = 3, unit = TimeUnit.MINUTES)
    void verifyPalOnly() throws Exception {
        assumeTrue("1".equals(System.getenv("RACMC_P152_STONE_GATE")), "Serial stone gate was not requested");
        check(requestedPath("RACMC_P152_STONE_PAL_ISO"), Rac1DiscRevision.PAL_V2_00);
    }

    private static Path requestedPath(String name) {
        String path = System.getenv(name);
        assertTrue(path != null && !path.isBlank(), () -> "Serial stone gate requires claimed path " + name);
        return Path.of(path);
    }

    private NovalisWaterworksMedia.StoneSupportCandidate check(Path path, Rac1DiscRevision revision) throws Exception {
        long started = System.nanoTime();
        try (var manager = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("unused"))) {
            manager.verifyTemporarily(path).get(90, TimeUnit.SECONDS);
            double verificationTime = seconds(started);
            var disc = Rac1DiscCatalog.supported().profiles().stream()
                    .filter(profile -> profile.revision() == revision).findFirst().orElseThrow();
            try (var lease = manager.leaseCurrent()) {
                assertEquals(revision, lease.revision());
                assertEquals(revision.label() + "|" + disc.productCode() + "|" + disc.imageSha1(), lease.discKey());
            }
            long admissionStarted = System.nanoTime();
            var identity = new NovalisCollisionIdentity(2, V2_DIGEST);
            var admitted = NovalisCollisionMedia.loadMatching(manager::leaseCurrent, Map.of(NovalisLevel.LEVEL, identity))
                    .get(NovalisLevel.LEVEL);
            assertNotNull(admitted);
            assertEquals(identity, admitted.identity());
            assertSame(NovalisExteriorProfile.MARKERS_ONLY, admitted.profile());
            double admissionTime = seconds(admissionStarted);

            NovalisWaterworksMedia.StoneSupportCandidate candidate;
            try (var lease = manager.leaseCurrent()) {
                candidate = NovalisWaterworksMedia.readStoneSupportCandidate(lease);
            }
            assertEquals(admitted.waterworks().stones(), candidate.ready().stones());
            assertEquals(admitted.waterworks().route().paths(), candidate.ready().route().paths());
            var chute = new ArrayList<ChuteWitness>();
            var counts = new ArrayList<String>();
            var paths = admitted.waterworks().route().paths();
            assertEquals(CHUTE.size(), paths.size());
            for (int i = 0; i < CHUTE.size(); i++) {
                var trim = CHUTE.get(i);
                var route = paths.get(i);
                assertEquals(trim.end, route.size(), "Unexpected spline " + trim.route + " point count");
                var samples = chuteWitnesses(admitted.mesh(), route.subList(trim.from, trim.end));
                long sweeps = samples.stream().filter(sample -> sample.step.lengthSqr() > 0).count();
                assertTrue(sweeps > 0, "No moving lower-chute body witness for spline " + trim.route);
                counts.add("%d:%d-%d:%d/%dposes:%dsweeps".formatted(trim.route, trim.from, trim.end - 1,
                        samples.size(), trim.end - trim.from, sweeps));
                chute.addAll(samples);
            }
            var reload = checkPersistence(candidate.ready().stones().stones());
            var hulls = new ArrayList<String>();
            int legacyOverlaps = 0;
            for (int i = 0; i < OUTER.size(); i++) {
                var stone = candidate.ready().stones().stones().get(i);
                assertEquals(WaterworksStones.ROWS.get(i), stone.placement());
                var drops = fallDrops(stone, 16 + i * 5, 38 + i * 5);
                var top = candidate.support().get(i);
                checkSupport(admitted.mesh(), stone, top, OUTER.get(i), SETTLED_HEIGHTS.get(i));
                for (double drop : drops) {
                    var pivot = stone.atDrop(drop);
                    var existing = legacyCap(pivot);
                    for (var sample : chute) {
                        if (existing.overlaps(sample.body)) {
                            legacyOverlaps++;
                            continue;
                        }
                        var sweep = top.sweep(pivot, sample.body, sample.step);
                        double clipped = sweep.embedded() ? 0
                                : sweep.contact().map(TriangleMesh.Contact::fraction).orElse(1.0);
                        double baseline = existing.sweep(sample.body, sample.step);
                        assertTrue(!sweep.embedded() && clipped + 1e-6 >= baseline,
                                "New chute obstruction at " + sample.body + " row " + stone.placement() + " drop " + drop);
                    }
                }
                var bounds = top.boundsAt(Vec3.ZERO);
                hulls.add(String.format(Locale.ROOT, "%d:%dfaces:(%.6f,%.6f,%.6f)..(%.6f,%.6f,%.6f):%dposes",
                        stone.placement(), candidate.tops().get(i).size(), bounds.minX, bounds.minY, bounds.minZ,
                        bounds.maxX, bounds.maxY, bounds.maxZ, drops.size()));
            }
            System.out.printf(Locale.ROOT, "P152 %s PASS product=%s isoSHA1=%s admission=v2/%s "
                            + "stoneTopSHA256=%s routeSHA256=%s class701=%s beyondCap=3 chute=%s legacyOverlaps=%d fall=16,21,26->38,43,48 "
                            + "persistence=%s verification=%.2fs admission=%.2fs total=%.2fs%n",
                    revision, disc.productCode(), disc.imageSha1(), admitted.identity().digest(),
                    NovalisWaterworksMedia.stoneSupportDigest(candidate), routeDigest(paths),
                    hulls, counts, legacyOverlaps, reload, verificationTime, admissionTime, seconds(started));
            return candidate;
        }
    }

    private static String routeDigest(List<List<Vec3>> paths) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        var bytes = ByteBuffer.allocate(3 * Double.BYTES);
        for (var path : paths) {
            digest.update(bytes.clear().putInt(path.size()).flip());
            for (var point : path) {
                digest.update(bytes.clear().putDouble(point.x).putDouble(point.y).putDouble(point.z).flip());
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void checkSupport(TriangleMesh terrain, WaterworksStones.Stone stone, WaterworksStoneSupport top,
                                     Vec3 offset, double settledHeight) {
        for (double drop : new double[]{0, 7.5, 15}) {
            var pivot = stone.atDrop(drop);
            var center = top.clip(pivot, pivot.add(0, .04, 0), pivot.add(0, -.04, 0)).orElseThrow();
            assertEquals(settledHeight + 15 - drop, center.point().y, 1e-5);
            var at = pivot.add(offset);
            var ray = top.clip(pivot, at.add(0, .04, 0), at.add(0, -.04, 0)).orElseThrow();
            assertTrue(ray.normal().y > .99 && Math.abs(ray.point().y - pivot.y) < .02);
            var from = body(at.add(0, .25, 0));
            var down = new Vec3(0, -.5, 0);
            assertEquals(1, legacyCap(pivot).sweep(from, down), "The old cap unexpectedly supports the outer witness");
            var support = top.sweep(pivot, from, down);
            assertFalse(support.embedded());
            assertTrue(support.contact().orElseThrow().normal().y > .7);
            assertEquals(ray.point().y, from.minY + down.y * support.contact().orElseThrow().fraction(), .02);
            var outside = new Vec3(top.boundsAt(pivot).maxX + .31, pivot.y + .25, at.z);
            assertTrue(top.sweep(pivot, body(outside), down).contact().isEmpty());
            if (drop == 15) {
                assertFalse(terrain.overlaps(body(ray.point().add(0, .02, 0))), "Baked terrain obstructs the foothold");
            }
        }
    }

    private static List<Double> fallDrops(WaterworksStones.Stone stone, int firstMotion, int settled) {
        var frame = new WaterworksStones.Fall(stone.delayTicks(), 0, 0);
        var drops = new ArrayList<>(List.of(0.0));
        for (int tick = 1; tick <= settled; tick++) {
            frame = frame.next();
            if (tick < firstMotion) assertEquals(0, frame.drop());
            if (tick == firstMotion) assertTrue(frame.drop() > 0);
            if (tick < settled) assertTrue(frame.drop() < WaterworksStones.DROP);
            if (frame.drop() > drops.getLast()) drops.add(frame.drop());
        }
        assertEquals(15, frame.drop());
        return List.copyOf(drops);
    }

    private static String checkPersistence(List<WaterworksStones.Stone> stones) {
        for (int mask : new int[]{0, 1, 7}) {
            var saved = new CompoundTag();
            saved.putInt("Version", 1);
            saved.putInt("Fallen", mask);
            var tag = WaterworksStones.load(saved, null).save(new CompoundTag(), null);
            assertEquals(Set.of("Version", "Fallen"), tag.getAllKeys(), "Transient fall state leaked into the save");
            var reopened = WaterworksStones.load(tag, null);
            for (int i = 0; i < stones.size(); i++) {
                var stone = stones.get(i);
                assertEquals((mask & 1 << i) != 0, reopened.hasFallen(stone.placement()));
                double drop = reopened.hasFallen(stone.placement()) ? WaterworksStones.DROP : 0;
                assertEquals(stone.home().y - ((mask & 1 << i) == 0 ? 0 : 15), stone.atDrop(drop).y);
            }
        }
        return "masks 0/1/7";
    }

    private static List<ChuteWitness> chuteWitnesses(TriangleMesh terrain, List<Vec3> route) {
        var samples = new ArrayList<ChuteWitness>();
        AABB previous = null;
        for (Vec3 point : route) {
            var landed = chuteBody(terrain, point);
            if (previous != null) {
                var step = landed == null ? Vec3.ZERO : TriangleMovement.resolve(terrain, previous,
                        landed.getCenter().subtract(previous.getCenter()), List.of(), true, .6).displacement();
                samples.add(new ChuteWitness(previous, step));
            }
            previous = landed;
        }
        if (previous != null) samples.add(new ChuteWitness(previous, Vec3.ZERO));
        return samples;
    }

    private static AABB chuteBody(TriangleMesh terrain, Vec3 point) {
        var from = body(point.add(0, .7, 0));
        var down = new Vec3(0, -1.5, 0);
        var hit = terrain.sweep(from, down).contact().orElse(null);
        if (hit == null || hit.normal().y < .7) return null;
        var landed = from.move(0, down.y * hit.fraction() + .001, 0);
        return terrain.overlaps(landed) ? null : landed;
    }

    private static MechanismBox legacyCap(Vec3 pivot) {
        return new MechanismBox(pivot.add(0, -WaterworksStones.CAP_DEPTH / 2, 0),
                new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1),
                new Vec3(WaterworksStones.CAP_HALF, WaterworksStones.CAP_DEPTH / 2, WaterworksStones.CAP_HALF));
    }

    private static AABB body(Vec3 feet) {
        return new AABB(feet.x - .3, feet.y, feet.z - .3, feet.x + .3, feet.y + 1.8, feet.z + .3);
    }

    private static double seconds(long started) {
        return (System.nanoTime() - started) / 1e9;
    }
}
