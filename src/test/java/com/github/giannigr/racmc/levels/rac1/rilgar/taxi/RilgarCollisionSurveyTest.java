package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarWaterMedia;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCity;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCollisionProfile;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarTerrain;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Owner-local geometry survey. Keeps meshes in memory and prints only reduced observations. */
class RilgarCollisionSurveyTest {
    private static final AABB PLAYER = new AABB(-.3, 0, -.3, .3, 1.8, .3);
    private static final AABB BOARD = new AABB(-.39, 0, -.39, .39, 2, .39);

    @TempDir Path temp;

    @Test
    void fullLevelOnBothEditions() throws Exception {
        var ntsc = read("RACMC_RILGAR_NTSC", Rac1DiscRevision.NTSC_U_V1_00);
        var pal = read("RACMC_RILGAR_PAL", Rac1DiscRevision.PAL_V2_00);
        assertEquals(54978, ntsc.mesh().size());
        assertEquals(54982, pal.mesh().size());
        assertEquals(113, ntsc.waterFaces().size());
        assertEquals(new HashSet<>(ntsc.waterFaces()), new HashSet<>(pal.waterFaces()));
        assertEquals("a0226a173625fe984499a950411b09a7680ad9985c8d01e0d82049ef3ca2aca9", ntsc.geometrySha256());
        assertEquals("10576504f52732850b2ec61444078262263a07b6cc2902ad4505f475c303ecc1", pal.geometrySha256());
        survey(ntsc);
        survey(pal);
    }

    private Rac1StaticCollision.Result read(String key, Rac1DiscRevision revision) throws Exception {
        String path = System.getenv(key);
        assumeTrue(path != null && !path.isBlank(), "Supply both verified owner-local editions");
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("unused.properties"))) {
            media.verifyTemporarily(Path.of(path)).get(90, TimeUnit.SECONDS);
            try (var lease = media.leaseCurrent()) {
                assertEquals(revision, lease.revision());
                var tiles = RilgarWaterMedia.load(lease);
                assertEquals(48, tiles.size());
                assertEquals(691, tiles.stream().mapToInt(tile -> Integer.bitCount(tile.mask())).sum());
                assertEquals(37, tiles.stream().filter(tile -> tile.mask() == 65535).count());
                return Rac1StaticCollision.load(lease, Rac1ArtLevel.RILGAR_RACE_COURSE.number(),
                        RilgarCollisionProfile.BAKED);
            }
        }
    }

    private static void survey(Rac1StaticCollision.Result result) {
        var mesh = result.mesh();
        System.out.printf("L05 faces=%d bounds=%s%n", mesh.size(), result.solidBounds().orElseThrow());
        column(mesh, "landing", RilgarCity.LANDING);
        column(mesh, "station 2", RilgarCity.STATION_2_STAND);
        column(mesh, "station 4", RilgarCity.STATION_4_STAND);
        column(mesh, "host", RilgarCity.HOST_STAND);
        column(mesh, "host results", RilgarCity.HOST_RESULT_STAND);
        column(mesh, "tide gate", new Vec3(108, 55, 110));
        column(mesh, "lower city", new Vec3(102, 55, 61));
        column(mesh, "upper city", new Vec3(105, 61, 39));
        column(mesh, "station 1 district", new Vec3(120, 55, 11));
        column(mesh, "sewer lift upper", new Vec3(7, 83, 38));
        column(mesh, "sewer lift lower", new Vec3(7, 42, 38));
        column(mesh, "sewer tunnel", new Vec3(-37, 41, 12));
        column(mesh, "sewer basin", new Vec3(-60, 17, -6));
        feet(mesh, PLAYER, "landing", RilgarCity.LANDING);
        feet(mesh, PLAYER, "host", RilgarCity.HOST_STAND);
        feet(mesh, PLAYER, "host results", RilgarCity.HOST_RESULT_STAND);
        feet(mesh, BOARD, "course entry", RilgarRaceCourse.entry().position());
        feet(mesh, BOARD, "course exit", RilgarRaceCourse.exit().position());
        for (var pose : RilgarRaceCourse.startGrid()) feet(mesh, BOARD, "grid", pose.position());
        for (var pose : RilgarRaceCourse.recoverySpots()) feet(mesh, BOARD, "recovery", pose.position());
        for (var stop : TaxiRoute.Stop.values()) stands(mesh, stop);
        walk(mesh, "waterfront-to-taxi", RilgarCity.LANDING, List.of(RilgarCity.STATION_2_STAND));
        walk(mesh, "plaza-to-host", RilgarCity.STATION_4_STAND, List.of(RilgarCity.HOST_STAND));
        for (var route : List.of(TaxiRoute.OUTBOUND, TaxiRoute.RETURN)) taxi(mesh, route);
        water(result);
    }

    private static void feet(TriangleMesh mesh, AABB body, String label, Vec3 anchor) {
        var at = body.move(anchor);
        System.out.printf("%s envelope at %s: embedded=%s fitted=%s%n", label, anchor,
                mesh.overlaps(at), RilgarTerrain.fitFeet(mesh, anchor, at, .5));
    }

    private static void walk(TriangleMesh mesh, String label, Vec3 anchor, List<Vec3> waypoints) {
        var feet = RilgarTerrain.fitFeet(mesh, anchor, PLAYER.move(anchor), .5);
        if (feet == null) {
            System.out.printf("%s has no start fit at %s%n", label, anchor);
            return;
        }
        int samples = 0;
        for (var target : waypoints) {
            var start = feet;
            int steps = (int) Math.ceil(target.subtract(start).horizontalDistance() * 5);
            for (int step = 1; step <= steps; step++) {
                var sample = start.lerp(target, step / (double) steps);
                var request = new Vec3(sample.x - feet.x, -.04, sample.z - feet.z);
                var move = TriangleMovement.resolve(mesh, PLAYER.move(feet), request, List.of(), true, .6).displacement();
                feet = feet.add(move);
                var down = mesh.sweep(PLAYER.move(feet), new Vec3(0, -.40, 0));
                var hit = down.contact().orElse(null);
                if (hit == null || Math.abs(feet.x - sample.x) > .002 || Math.abs(feet.z - sample.z) > .002) {
                    System.out.printf("%s stopped at %s after %d samples, next=%s, support=%s%n",
                            label, feet, samples, sample, hit);
                    return;
                }
                feet = feet.add(0, -.40 * hit.fraction(), 0);
                samples++;
            }
        }
        System.out.printf("%s lower-bound walk query reached %s after %d samples%n", label, feet, samples);
    }

    private static void column(TriangleMesh mesh, String label, Vec3 anchor) {
        var from = anchor.add(0, 4, 0);
        var to = anchor.add(0, -8, 0);
        var hits = new ArrayList<Double>();
        while (from.y > to.y) {
            var hit = mesh.clip(from, to).orElse(null);
            if (hit == null) break;
            hits.add(hit.point().y);
            from = hit.point().add(0, -.001, 0);
        }
        System.out.printf("%s columns from %s: %s%n", label, anchor, hits);
    }

    private static void taxi(TriangleMesh mesh, TaxiRoute route) {
        int samples = 0;
        int blocked = 0;
        Vec3 first = null;
        int hullBlocks = 0;
        Vec3 firstHull = null;
        var previous = route.pose(0);
        for (double distance = 0; ; distance = route.advance(distance)) {
            var pose = route.pose(distance);
            var pivot = pose.pivot();
            var seat = TaxiSpace.seat(pivot);
            var passenger = PLAYER.move(seat);
            if (mesh.overlaps(passenger)) {
                blocked++;
                if (first == null) first = pivot;
            }
            if (!TaxiSpace.hullClear(mesh, previous, pose)) {
                hullBlocks++;
                if (firstHull == null) firstHull = pivot;
            }
            previous = pose;
            samples++;
            if (distance == route.length) break;
        }
        System.out.printf("Taxi %s passenger point-poses: %d/%d obstructed, first=%s%n",
                route.source, blocked, samples, first);
        System.out.printf("Taxi %s swept hull: %d/%d obstructed, first=%s%n",
                route.source, hullBlocks, samples, firstHull);
        assertEquals(0, blocked, () -> route.source + " passenger path meets baked terrain");
        assertEquals(0, hullBlocks, () -> route.source + " taxi hull meets baked terrain");
    }

    private static void stands(TriangleMesh mesh, TaxiRoute.Stop stop) {
        List<Vec3> fits = new ArrayList<>();
        for (int x = -6; x <= 6; x++) {
            for (int z = -6; z <= 6; z++) {
                var anchor = stop.pad.add(x * .5, 0, z * .5);
                var fit = RilgarTerrain.fitFeet(mesh, anchor, PLAYER.move(anchor), 1.5);
                if (fit == null || fit.distanceToSqr(stop.dock) > 16) continue;
                var eye = fit.add(0, 1.62, 0);
                if (mesh.clip(eye, TaxiSpace.seat(stop.dock)).isEmpty()
                        && mesh.clip(eye, stop.dock.add(0, .35, 0)).isEmpty()) fits.add(fit);
            }
        }
        fits.sort(java.util.Comparator.comparingDouble(stop.pad::distanceToSqr));
        System.out.printf("Taxi %s stand survey: %d supports, closest candidates %s%n",
                stop, fits.size(), fits.stream().limit(8).toList());
    }

    private static void water(Rac1StaticCollision.Result result) {
        var remaining = new ArrayList<>(result.waterFaces());
        while (!remaining.isEmpty()) {
            var component = new ArrayList<Rac1StaticCollision.WaterFace>();
            var vertices = new HashSet<Vec3>();
            component.add(remaining.removeFirst());
            for (int i = 0; i < component.size(); i++) {
                var face = component.get(i).triangle();
                vertices.addAll(List.of(face.a(), face.b(), face.c()));
                for (var candidate = remaining.iterator(); candidate.hasNext();) {
                    var marker = candidate.next();
                    var triangle = marker.triangle();
                    if (vertices.contains(triangle.a()) || vertices.contains(triangle.b())
                            || vertices.contains(triangle.c())) {
                        component.add(marker);
                        candidate.remove();
                    }
                }
            }
            var bounds = vertices.stream().map(point -> new AABB(point, point)).reduce(AABB::minmax).orElseThrow();
            long beds = component.stream().filter(face -> {
                var triangle = face.triangle();
                var center = triangle.a().add(triangle.b()).add(triangle.c()).scale(1.0 / 3);
                return result.mesh().clip(center.add(0, -.01, 0), center.add(0, -12, 0)).isPresent();
            }).count();
            System.out.printf(Locale.ROOT, "Water-marker component faces=%d centroid rays hitting solids=%d bounds=%s%n",
                    component.size(), beds, bounds);
        }
    }
}
