package com.github.giannigr.racmc.gameplay.collision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisWaterVolume;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Six exact poses, one claimed NTSC image, no world. Reports geometry separately from sprint state. */
class NovalisTunnelVolumeProbe {
    @TempDir Path temp;

    private record Pose(String label, double x, double y, double z, double height, double eyeHeight) {}

    @Test
    void distinguishesAFirstRoofHitFromAnOpenBedWithoutWettingTheBore() {
        var bed = plane(1, true, 0, 4);
        var cover = plane(4, false, 0, 1.5);
        var surface = plane(6, true, 0, 4);
        var highCover = plane(7, false, 1.5, 4);
        var mesh = new TriangleMesh(List.of(cover, bed, highCover));
        var result = new Rac1StaticCollision.Result(mesh, List.of(31, 31, 31),
                List.of(new Rac1StaticCollision.WaterFace(surface, 0)), List.of(), Optional.empty(), "",
                new Rac1StaticCollision.Census(0, 0, 3, 0, 0, 0, Map.of(31, 3)), mesh.size(), 1);
        var volume = new NovalisWaterVolume(result);

        assertTrue(volume.contains(new Vec3(2, 2.4, .2)), "roof above the tagged surface leaves covered water wet");
        assertTrue(volume.contains(new Vec3(.4, 2.4, 3.5)), "water can reach a geometrically open end");
        assertFalse(volume.contains(new Vec3(.4, 2.4, .2)), "do not wet the bore below the first roof hit");
        assertTrue(volume.contains(new Vec3(.4, 5, .2)), "water can still be present above the same roof");
        var hits = layers(result, new Vec3(.4, 6, .2), 0);
        assertEquals(2, hits.size());
        var first = mesh.clip(new Vec3(.4, 6, .2), new Vec3(.4, 0, .2)).orElseThrow();
        assertEquals(1, first.normal().y(), 1e-9);
        assertEquals(-1, mesh.faceNormal(first.triangleId()).y(), 1e-9);
    }

    @Test
    void sampleOpenCoveredAndExitColumnsForEachTunnel() throws Exception {
        String disc = System.getenv("RACMC_P152_TUNNEL_NTSC_ISO");
        String points = System.getenv("RACMC_P152_TUNNEL_POINTS");
        assumeTrue(disc != null && points != null, "Requires the claimed NTSC disc and localized tunnel poses");
        var poses = parse(points);
        try (var manager = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("unused"))) {
            manager.verifyTemporarily(Path.of(disc)).get(90, TimeUnit.SECONDS);
            try (var lease = manager.leaseCurrent()) {
                assertEquals(Rac1DiscRevision.NTSC_U_V1_00, lease.revision());
                var collision = Rac1StaticCollision.load(lease, NovalisLevel.SOURCE_LEVEL_ID, NovalisLevel.EXTERIOR_COLLISION);
                var volume = new NovalisWaterVolume(collision);
                var markers = new TriangleMesh(volume.ceilings());
                // R41 controls: known roof above a real tagged river/bed and a distinct dry gate threshold.
                var wetControl = new Pose("control-covered-river", -60.171310, 46, -58.434762, 1.8, 1.62);
                var dryControl = new Pose("control-dry-mushroom-gate", -36.853241, 62.8, 27.063110, 1.8, 1.62);
                assertTrue(volume.contains(new Vec3(wetControl.x, wetControl.y + wetControl.eyeHeight, wetControl.z)));
                assertFalse(volume.contains(new Vec3(dryControl.x, dryControl.y + dryControl.eyeHeight, dryControl.z)));
                report(collision, volume, markers, wetControl);
                report(collision, volume, markers, dryControl);
                for (var pose : poses) report(collision, volume, markers, pose);
            }
        }
    }

    private static List<Pose> parse(String specification) {
        var poses = new ArrayList<Pose>();
        for (String line : specification.split(";")) {
            var parts = line.split(",");
            assertEquals(6, parts.length, "Each pose is label,x,y,z,bodyHeight,eyeHeight");
            var pose = new Pose(parts[0].strip(), Double.parseDouble(parts[1]), Double.parseDouble(parts[2]),
                    Double.parseDouble(parts[3]), Double.parseDouble(parts[4]), Double.parseDouble(parts[5]));
            assertTrue(Math.abs(pose.x) < 128 && pose.y > 40 && pose.y < 115 && Math.abs(pose.z) < 190
                    && pose.height >= .5 && pose.height <= 2 && pose.eyeHeight > 0 && pose.eyeHeight < pose.height);
            poses.add(pose);
        }
        assertEquals(6, poses.size());
        assertEquals(Set.of("rock-in", "rock-under", "rock-out", "lined-in", "lined-under", "lined-out"),
                poses.stream().map(Pose::label).collect(Collectors.toSet()));
        return poses;
    }

    private static void report(Rac1StaticCollision.Result collision, NovalisWaterVolume volume, TriangleMesh markers,
                               Pose pose) {
        var eye = new Vec3(pose.x, pose.y + pose.eyeHeight, pose.z);
        var body = new AABB(pose.x - .3, pose.y, pose.z - .3, pose.x + .3, pose.y + pose.height, pose.z + .3);
        var contact = volume.contact(body.deflate(.001));
        System.out.printf("%s feet=(%.4f, %.4f, %.4f) rawBodyDepth=%.5f rawEyeWet=%s standingOrSwimBoxClear=%s%n",
                pose.label, pose.x, pose.y, pose.z, contact == null ? 0 : contact.depth(),
                volume.contains(eye), !collision.mesh().overlaps(body));
        var from = new Vec3(pose.x, pose.y + 8, pose.z);
        var to = new Vec3(pose.x, pose.y - 8, pose.z);
        for (int i = 0; i < 12; i++) {
            var marker = markers.clip(from, to).orElse(null);
            if (marker == null) break;
            var ceiling = marker.point();
            System.out.printf("  marker Y=%.5f upward=%s solid layers from marker: %s%n", ceiling.y,
                    markers.faceNormal(marker.triangleId()).y, layers(collision, ceiling.add(0, 1e-5, 0), ceiling.y - 8));
            from = ceiling.add(0, -1e-5, 0);
        }
        System.out.printf("  solid layers from eye toward bed: %s; overhead: %s%n",
                layers(collision, eye, pose.y - 8), layers(collision, eye, eye.y + 4));
        // Record actor suppression, actual body/eye fluids, pose and Sprint flags separately in future authorized runtime.
    }

    private static List<String> layers(Rac1StaticCollision.Result collision, Vec3 start, double endY) {
        var result = new ArrayList<String>();
        var mesh = collision.mesh();
        double direction = Math.signum(endY - start.y);
        var end = new Vec3(start.x, endY, start.z);
        for (int i = 0; i < 12 && (endY - start.y) * direction > 0; i++) {
            var hit = mesh.clip(start, end).orElse(null);
            if (hit == null) break;
            int face = hit.triangleId();
            result.add("id=%d y=%.5f signedNy=%+.4f hitNy=%+.4f material=%d".formatted(face,
                    hit.point().y, mesh.faceNormal(face).y, hit.normal().y, collision.solidSurfaceTypes().get(face)));
            start = hit.point().add(0, direction * 1e-5, 0);
        }
        return result;
    }

    private static TriangleMesh.Triangle plane(double y, boolean up, double minX, double maxX) {
        var a = new Vec3(minX, y, 0);
        var b = new Vec3(minX, y, 4);
        var c = new Vec3(maxX, y, 0);
        return up ? new TriangleMesh.Triangle(a, b, c) : new TriangleMesh.Triangle(a, c, b);
    }
}
