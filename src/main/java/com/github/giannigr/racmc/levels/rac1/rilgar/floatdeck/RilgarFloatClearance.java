package com.github.giannigr.racmc.levels.rac1.rilgar.floatdeck;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Conservative certificate for an exact rocker interval; ambiguity is a hold. */
public final class RilgarFloatClearance {
    private static final double SKIN = 1e-6;
    private static final double SUPPORT = 1e-4;
    private static final int MAX_SPLITS = 8;

    /**
     * Same-tick, complete loaded scene for this predecessor (null at initialization). Coverage
     * includes the border/build limits and all relevant block shapes, other accepted mechanisms and
     * bodies. Other meshes must stay fixed for the interval; otherwise supply their conservative
     * swept obstruction boxes. Supply each upright body once as an obstacle or a rider. An
     * unavailable scene must be passed as null. No queries in this class load or read a level.
     */
    public record Scene(TriangleMesh baked, RilgarFloatMotion.Frame predecessor, AABB coverage,
                        List<TriangleMesh> otherMeshes, List<AABB> obstacles, List<Rider> riders) {
        public Scene {
            otherMeshes = List.copyOf(otherMeshes);
            obstacles = List.copyOf(obstacles);
            riders = List.copyOf(riders);
        }
    }

    public record Rider(Vec3 feet, AABB upright) {}

    private record Supported(Rider rider, Vec3 localFeet, Vec3 localContact, double feetRadius, double contactRadius) {}

    private RilgarFloatClearance() {}

    static boolean clear(RilgarFloatMotion motion, TriangleMesh baked, Scene scene,
                         RilgarFloatMotion.Frame before, RilgarFloatMotion.Frame after) {
        if (scene == null || scene.baked != baked || scene.predecessor != (before == after ? null : before)) {
            return false;
        }
        var supported = new ArrayList<Supported>(scene.riders.size());
        for (var rider : scene.riders) {
            var support = support(before, rider);
            if (support == null) return false;
            var destination = after.pose().world(support.localFeet);
            var endpoint = rider.upright.move(destination.subtract(rider.feet));
            // Also cover the normal upright packet/movement axis path against the external scene.
            if (!open(scene, rider.upright.minmax(endpoint).inflate(SKIN).expandTowards(0, -SUPPORT, 0))) return false;
            supported.add(support);
        }
        var arc = RilgarFloatMotion.arc(before.clock(), after.clock());
        return interval(motion, arc, scene, supported, 0, before == after ? 0 : 1, 0);
    }

    private static Supported support(RilgarFloatMotion.Frame before, Rider rider) {
        var box = rider.upright;
        var feet = rider.feet;
        var center = box.getCenter();
        if (!TriangleMovement.hasVolume(box) || !(feet.distanceToSqr(new Vec3(center.x, box.minY, center.z)) < SKIN * SKIN)) {
            return null;
        }
        var mesh = before.surface().mesh();
        var down = new Vec3(0, -SUPPORT, 0);
        var contact = mesh.sweep(box, down).contact().orElse(null);
        var hit = mesh.clip(feet, feet.add(down)).orElse(null);
        if (contact == null || hit == null || contact.normal().y <= 0 || contact.triangleId() != hit.triangleId()) {
            return null;
        }
        var localFeet = before.pose().local(feet);
        var localContact = before.pose().local(hit.point());
        return new Supported(rider, localFeet, localContact, localFeet.length(), localContact.length());
    }

    private static boolean interval(RilgarFloatMotion motion, RilgarFloatMotion.Arc arc, Scene scene,
                                    List<Supported> riders, double low, double high, int depth) {
        double mid = low + (high - low) * .5;
        double turn = arc.angularTravel() * Math.max(mid - low, high - mid);
        if (envelopesClear(motion, scene, riders, motion.between(arc, mid), turn)) return true;
        return depth < MAX_SPLITS && low < mid && mid < high
                && interval(motion, arc, scene, riders, low, mid, depth + 1)
                && interval(motion, arc, scene, riders, mid, high, depth + 1);
    }

    private static boolean envelopesClear(RilgarFloatMotion motion, Scene scene, List<Supported> riders,
                                          RilgarFloatMotion.Pose pose, double turn) {
        var faces = new ArrayList<TriangleMesh.Triangle>(motion.localFaces().size());
        double hullTravel = motion.hullRadius() * turn;
        for (var local : motion.localFaces()) {
            var face = RilgarFloatMotion.transform(pose, local);
            // Every vertex stays within this angular-travel bound, and every interior point
            // is their convex combination. Check against the shared terrain collision query.
            double travel = RilgarFloatMotion.radius(local) * turn;
            AABB band = new AABB(face.a(), face.b()).minmax(new AABB(face.c(), face.c())).inflate(travel + SKIN);
            if (!open(scene, band)) return false;
            faces.add(face);
        }
        if (riders.isEmpty()) return true;
        var mesh = new TriangleMesh(faces);
        var bodyBands = new ArrayList<AABB>(riders.size());
        for (var support : riders) {
            var feet = pose.world(support.localFeet);
            var box = support.rider.upright.move(feet.subtract(support.rider.feet));
            double bodyTravel = support.feetRadius * turn;
            var band = box.inflate(bodyTravel + SKIN);
            if (!open(scene, band.expandTowards(0, -SUPPORT, 0))
                    || bodyBands.stream().anyMatch(band::intersects)) return false;
            bodyBands.add(band);

            var contact = pose.world(support.localContact);
            double relativeTravel = bodyTravel + support.contactRadius * turn + SKIN;
            if (contact.x <= box.minX + relativeTravel || contact.x >= box.maxX - relativeTravel
                    || contact.z <= box.minZ + relativeTravel || contact.z >= box.maxZ - relativeTravel
                    || box.minY - contact.y + relativeTravel >= SUPPORT) return false;
            // Against the moving hull, bound relative motion as well. Exact support is not
            // exempt from overlap; a seam or zero-margin pose can conservatively hold.
            if (mesh.overlaps(box.inflate(bodyTravel + hullTravel + SKIN))) return false;
        }
        return true;
    }

    private static boolean open(Scene scene, AABB band) {
        return scene.coverage != null && scene.coverage.minmax(band).equals(scene.coverage)
                && !scene.baked.overlaps(band)
                && scene.otherMeshes.stream().noneMatch(mesh -> mesh.overlaps(band))
                && scene.obstacles.stream().noneMatch(band::intersects);
    }
}
