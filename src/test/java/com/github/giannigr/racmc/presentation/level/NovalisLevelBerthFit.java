package com.github.giannigr.racmc.presentation.level;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.SceneryKind;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

/** Continuous CPU shape-vs-art sweeps against the packed scene, with no server shapes. */
final class NovalisLevelBerthFit {
    private static final Vec3 BODY = new Vec3(.299, .899, .299);
    private static final Vec3 CROUCH = new Vec3(.299, .749, .299);
    private static final Vec3 CAMERA = new Vec3(.1, .1, .1);
    private static final List<Vec3> WEST = List.of(
            new Vec3(.5, 65, .5), new Vec3(1.5, 65, 3.5),
            new Vec3(1.5, 65, 4.5), new Vec3(1.5, 65.5, 5.5), new Vec3(1.5, 66, 6.5),
            new Vec3(1.5, 66, 11.5), new Vec3(2, 66, 15), new Vec3(2, 66, 21));
    private static final List<Vec3> DIRECT = List.of(
            new Vec3(4.5, 65, 4.5), new Vec3(4.5, 65.5, 5.5), new Vec3(4.5, 66, 6.5),
            new Vec3(4, 66, 9), new Vec3(2, 66, 15), new Vec3(2, 66, 21));

    private NovalisLevelBerthFit() {}

    static void verify(Rac1LevelArt art, NovalisLevelScene scene) {
        var instances = NovalisLevelScene.exteriorInstances(art);
        var ship = instances.stream().filter(i -> i.key().kind() == SceneryKind.MOBY && i.key().id() == 531
                && i.id() == 983).findFirst().orElseThrow();
        int ordinal = art.terrain().size() + instances.indexOf(ship);
        AABB bounds = scene.parts().get(ordinal).bounds().deflate(.001);
        System.out.printf("%s parked ship bounds min %.9f %.9f %.9f, max %.9f %.9f %.9f%n",
                art.revision(), bounds.minX, bounds.minY, bounds.minZ, bounds.maxX, bounds.maxY, bounds.maxZ);
        assertEquals(2.397915024, bounds.minX, .00001);
        assertEquals(65.865688120, bounds.minY, .00001);
        assertEquals(10.820131193, bounds.maxZ, .00001);

        var directBody = sweep(scene, art.terrain().size(), instances, sweeps(DIRECT, .9, BODY, 0));
        assertTrue(directBody.getOrDefault("MOBY 531 #983", 0) > 0,
                "The old center approach actually intersects more than the ship's bounding box");
        var westBody = sweep(scene, art.terrain().size(), instances, sweeps(WEST, .9, BODY, 0));
        var westCrouch = sweep(scene, art.terrain().size(), instances, sweeps(WEST, .75, CROUCH, 0));
        var eyes = sweep(scene, art.terrain().size(), instances, sweeps(WEST, 1.62, CAMERA, 0));
        var exactEyes = sweep(scene, art.terrain().size(), instances, sweeps(WEST, 1.62, Vec3.ZERO, 0), true);
        var trailing = sweep(scene, art.terrain().size(), instances, sweeps(WEST, 1.62, CAMERA, 4));
        var exactTrailing = sweep(scene, art.terrain().size(), instances, sweeps(WEST, 1.62, Vec3.ZERO, 4), true);
        var freeOrbit = sweep(scene, art.terrain().size(), instances, discretionaryCamera());
        assertEquals(0, westBody.getOrDefault("MOBY 531 #983", 0), "Standing side route clears the full parked mesh");
        assertEquals(0, westCrouch.getOrDefault("MOBY 531 #983", 0), "Crouched side route clears the full parked mesh");
        assertEquals(0, eyes.getOrDefault("MOBY 531 #983", 0), "First-person side route clears the parked mesh");
        assertEquals(0, trailing.getOrDefault("MOBY 531 #983", 0), "Forward-facing trailing camera proxy clears the parked mesh");
        System.out.printf("%s full berth sweeps: center-body %s, west-body %s, west-crouch %s, west-eye %s, "
                        + "PVS-visible eye center %s, west-trailing %s, PVS-visible trailing center %s, "
                        + "discretionary third-person directions %s%n",
                art.revision(), directBody, westBody, westCrouch, eyes, exactEyes, trailing, exactTrailing, freeOrbit);
    }

    private static List<Sweep> sweeps(List<Vec3> waypoints, double height, Vec3 extent, double trailing) {
        var intervals = new ArrayList<Sweep>();
        Vec3 previousEnd = null;
        for (int i = 0; i + 1 < waypoints.size(); i++) {
            Vec3 from = waypoints.get(i);
            Vec3 to = waypoints.get(i + 1);
            Vec3 offset = new Vec3(from.x - to.x, 0, from.z - to.z).normalize().scale(trailing).add(0, height, 0);
            Vec3 start = from.add(offset);
            Vec3 end = to.add(offset);
            if (previousEnd != null && !previousEnd.equals(start)) {
                intervals.add(new Sweep(previousEnd, start, extent));
            }
            intervals.add(new Sweep(start, end, extent));
            previousEnd = end;
        }
        return intervals;
    }

    private static List<Sweep> discretionaryCamera() {
        var intervals = new ArrayList<Sweep>();
        for (int angle = 0; angle < 8; angle++) {
            double yaw = angle * Math.PI / 4;
            Vec3 zoom = new Vec3(4 * Math.cos(yaw), 0, 4 * Math.sin(yaw));
            Vec3 previous = null;
            for (Vec3 waypoint : WEST) {
                Vec3 eye = waypoint.add(0, 1.62, 0);
                Vec3 camera = eye.add(zoom);
                intervals.add(new Sweep(eye, camera, CAMERA));
                if (previous != null) {
                    intervals.add(new Sweep(previous, camera, CAMERA));
                }
                previous = camera;
            }
        }
        return intervals;
    }

    private static Map<String, Integer> sweep(NovalisLevelScene scene, int terrainCount,
                                               List<Rac1LevelArt.Instance> instances, List<Sweep> route) {
        return sweep(scene, terrainCount, instances, route, false);
    }

    private static Map<String, Integer> sweep(NovalisLevelScene scene, int terrainCount,
                                               List<Rac1LevelArt.Instance> instances, List<Sweep> route,
                                               boolean checkCameraVisibility) {
        var contacts = new TreeMap<String, Integer>();
        for (var page : scene.pages()) {
            var vertices = ByteBuffer.wrap(page.vertices()).order(ByteOrder.nativeOrder());
            var indices = ByteBuffer.wrap(page.indices()).order(ByteOrder.nativeOrder());
            for (var span : page.spans()) {
                if (span.dryFrame() != 0) continue;
                var matching = route.stream().filter(probe -> probe.region().intersects(span.part().bounds())).toList();
                if (matching.isEmpty()) {
                    continue;
                }
                for (int i = span.first(); i < span.first() + span.count(); i += 3) {
                    Vec3 a = read(scene, vertices, indices, i);
                    Vec3 b = read(scene, vertices, indices, i + 1);
                    Vec3 c = read(scene, vertices, indices, i + 2);
                    if (matching.stream().anyMatch(probe -> touches(scene, span.part(), probe, a, b, c, checkCameraVisibility))) {
                        int ordinal = span.part().ordinal();
                        String name = "terrain";
                        if (ordinal >= terrainCount) {
                            var instance = instances.get(ordinal - terrainCount);
                            name = instance.key().kind() + " " + instance.key().id() + " #" + instance.id();
                        }
                        if (checkCameraVisibility) {
                            name += "/" + page.material().alpha() + "/" + page.material().texture();
                        }
                        contacts.merge(name, 1, Integer::sum);
                    }
                }
            }
        }
        return contacts;
    }

    private static boolean touches(NovalisLevelScene scene, NovalisLevelScene.Part part, Sweep sweep, Vec3 a, Vec3 b,
                                    Vec3 c, boolean checkCameraVisibility) {
        double entry = contact(sweep, a, b, c);
        if (!Double.isFinite(entry)) {
            return false;
        }
        if (!checkCameraVisibility) {
            return true;
        }
        var eye = sweep.start().lerp(sweep.end(), entry);
        var source = scene.worldToSource().transformPosition(new Vector3d(eye.x, eye.y, eye.z));
        var visibility = scene.visibility();
        return visibility.visible(visibility.maskAt(source.x, source.y, source.z), part.visibilityBit());
    }

    private static Vec3 read(NovalisLevelScene scene, ByteBuffer vertices, ByteBuffer indices, int i) {
        int offset = NovalisLevelRetailRenderTest.offset(indices, i);
        return scene.origin().add(vertices.getFloat(offset), vertices.getFloat(offset + 4), vertices.getFloat(offset + 8));
    }

    private static double contact(Sweep sweep, Vec3 a, Vec3 b, Vec3 c) {
        var interval = new double[] {0, 1};
        Vec3 corner = sweep.extent();
        Vec3 movement = sweep.end().subtract(sweep.start());
        var ux = new Vec3(1, 0, 0);
        var uy = new Vec3(0, 1, 0);
        var uz = new Vec3(0, 0, 1);
        Vec3 ab = b.subtract(a);
        Vec3 bc = c.subtract(b);
        Vec3 ca = a.subtract(c);
        for (Vec3 axis : new Vec3[] {ux, uy, uz, ab.cross(bc),
                ux.cross(ab), ux.cross(bc), ux.cross(ca),
                uy.cross(ab), uy.cross(bc), uy.cross(ca),
                uz.cross(ab), uz.cross(bc), uz.cross(ca)}) {
            if (axis.lengthSqr() < 1e-14) {
                continue;
            }
            // Project the whole moving box and fixed triangle onto each separating axis.
            double radius = Math.abs(axis.x) * corner.x + Math.abs(axis.y) * corner.y + Math.abs(axis.z) * corner.z;
            double ta = axis.dot(a), tb = axis.dot(b), tc = axis.dot(c);
            double center = axis.dot(sweep.start());
            double lo = Math.min(ta, Math.min(tb, tc)) - radius - center;
            double hi = Math.max(ta, Math.max(tb, tc)) + radius - center;
            double velocity = axis.dot(movement);
            if (Math.abs(velocity) < 1e-12) {
                if (lo > 0 || hi < 0) {
                    return Double.POSITIVE_INFINITY;
                }
                continue;
            }
            double entry = lo / velocity, exit = hi / velocity;
            interval[0] = Math.max(interval[0], Math.min(entry, exit));
            interval[1] = Math.min(interval[1], Math.max(entry, exit));
            if (interval[0] > interval[1]) {
                return Double.POSITIVE_INFINITY;
            }
        }
        return interval[0];
    }

    private record Sweep(Vec3 start, Vec3 end, Vec3 extent, AABB region) {
        Sweep(Vec3 start, Vec3 end, Vec3 extent) {
            this(start, end, extent, new AABB(start, end).inflate(extent.x, extent.y, extent.z));
        }
    }
}
