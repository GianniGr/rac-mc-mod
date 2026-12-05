package com.github.giannigr.racmc.levels.rac1.kerwan;

import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Derives stance, exact release envelope and landing against the same admitted mesh as the cable. */
public final class KerwanCableLayout {
    static final int SOURCE_HZ = 60;
    static final int SUBSTEPS = 3;
    static final double SCALE = KerwanLevel.BLOCKS_PER_SOURCE_UNIT;
    static final double CRUISE = 14 * SCALE / SOURCE_HZ;
    static final double ACCELERATION = 9 * SCALE / (SOURCE_HZ * SOURCE_HZ);
    static final double EXIT_GRAVITY = 24 * SCALE / (SOURCE_HZ * SOURCE_HZ);
    static final double EPSILON = 2e-6;
    static final AABB PLAYER = new AABB(-.3, 0, -.3, .3, 1.8, .3);
    static final double ENTRY_PROGRESS = 3;
    public static final double HAND_RISE = 1.34 * SCALE;
    public static final double HAND_FORWARD = .3 * SCALE;
    private static final Vec3 HAND_HEIGHT = new Vec3(0, HAND_RISE, 0);

    /** Original IDs 0/1/2, in first-island, tower and finish-return order. */
    public record Route(int id, Vec3 start, Vec3 end, Vec3 direction, Vec3 handOffset, Vec3 sphere,
                        double radiusSquared, Vec3 entry, List<ExitStep> exit, Vec3 landing) {
        public Route {
            exit = List.copyOf(exit);
        }

        Vec3 railFeet(double distance) {
            return start.add(direction.scale(distance)).subtract(handOffset);
        }

        double length() {
            return start.distanceTo(end);
        }
    }

    public record ExitStep(Vec3 request, Vec3 accepted) {}

    private KerwanCableLayout() {}

    public static Route fit(OriginalCollisionProfile profile, TriangleMesh mesh, int id, Vec3 start, Vec3 end,
                            Vec3 sphere, double radius) throws IOException {
        double length = start.distanceTo(end);
        if (id < 0 || id >= 3 || !(length > 32 && length < 80) || !(end.y < start.y) || !(radius > 0)
                || !profile.footprint().contains(new AABB(start, end).inflate(4))) throw invalid(id, "bounds");
        Vec3 direction = end.subtract(start).scale(1 / length);
        Vec3 horizontal = new Vec3(direction.x, 0, direction.z).normalize();
        Vec3 handOffset = handOffset(horizontal);
        // Both retail editions have a clear normal jump on these measured offsets along the source lines.
        var probe = start.add(direction.scale(id == 0 ? 1.25 : 1)).subtract(handOffset).add(0, .35, 0);
        Vec3 entry = mesh.clip(probe, probe.add(0, -4, 0)).filter(hit -> hit.normal().y > .7)
                .orElseThrow(() -> invalid(id, "entry floor")).point();
        if (!supported(mesh, entry)) throw invalid(id, "entry stance");
        var route = new Route(id, start, end, direction, handOffset, sphere, radius * radius, entry, List.of(), Vec3.ZERO);
        Vec3 feet = entry;
        double vertical = .42;
        double caught = -1;
        for (int tick = 0; tick < 12; tick++) {
            Vec3 jump = new Vec3(0, vertical, 0);
            if (!clear(mesh, feet, jump)) break;
            feet = feet.add(jump);
            caught = contact(route, feet.add(handOffset), false);
            if (caught >= 0) break;
            vertical = (vertical - .08) * .98;
        }
        Vec3 endFeet = route.railFeet(length);
        if (caught < 0 || !clear(mesh, feet, route.railFeet(caught).subtract(feet))
                || !clear(mesh, route.railFeet(caught), endFeet.subtract(route.railFeet(caught)))) {
            throw invalid(id, "jump or swept path");
        }
        var exit = new ArrayList<ExitStep>(5);
        feet = endFeet;
        Vec3 velocity = direction.scale(CRUISE);
        int clips = 0;
        for (int index = 0; index < 5; index++) {
            Vec3 requested = velocity.add(0, -EXIT_GRAVITY, 0);
            if (mesh.overlaps(PLAYER.move(feet))) throw invalid(id, "release overlap");
            velocity = TriangleMovement.resolve(mesh, PLAYER.move(feet), requested, List.of(), false, 0).displacement();
            if (!TriangleMovement.reaches(velocity, requested)) clips++;
            exit.add(new ExitStep(requested, velocity));
            feet = feet.add(velocity);
        }
        if (clips != (id == 2 ? 1 : 0)) throw invalid(id, "release clip");
        Vec3 landing = landing(mesh, feet, velocity.scale(SUBSTEPS), id);
        return new Route(id, start, end, direction, handOffset, sphere, radius * radius, entry, exit, landing);
    }

    static double contact(Route route, Vec3 hand, boolean attack) {
        if (hand.distanceToSqr(route.sphere()) > route.radiusSquared()) return -1;
        double along = Math.clamp(hand.subtract(route.start()).dot(route.direction()), 0, route.length());
        var error = hand.subtract(route.start().add(route.direction().scale(along)));
        return error.horizontalDistance() < 1.7 * SCALE && error.y > (attack ? -1.2 : -.7) * SCALE
                && error.y < .4 * SCALE ? along : -1;
    }

    static Vec3 handOffset(Vec3 forward) {
        return HAND_HEIGHT.add(forward.scale(HAND_FORWARD));
    }

    static double contactBelowEntry(Route route, Vec3 feet, boolean attack) {
        // A straight jump under the wire can reach it without pointing the camera down the line.
        // Limit this second probe to the existing forward hand offset from the entry's footprint.
        var direction = route.direction();
        var horizontal = new Vec3(direction.x, 0, direction.z);
        var fromStart = feet.subtract(route.start());
        double station = fromStart.dot(horizontal) / horizontal.lengthSqr();
        if (!(station >= 0 && station <= ENTRY_PROGRESS)
                || fromStart.subtract(horizontal.scale(station)).horizontalDistanceSqr() > HAND_FORWARD * HAND_FORWARD) {
            return -1;
        }
        return contact(route, feet.add(HAND_HEIGHT), attack);
    }

    private static boolean clear(TriangleMesh mesh, Vec3 from, Vec3 movement) {
        var sweep = mesh.sweep(PLAYER.move(from), movement);
        return !sweep.embedded() && sweep.contact().filter(hit -> hit.fraction() < 1 - EPSILON).isEmpty()
                && !mesh.overlaps(PLAYER.move(from.add(movement)));
    }

    private static Vec3 landing(TriangleMesh mesh, Vec3 feet, Vec3 velocity, int id) throws IOException {
        for (int tick = 0; tick < 30; tick++) {
            if (mesh.overlaps(PLAYER.move(feet))) break;
            var actual = TriangleMovement.resolve(mesh, PLAYER.move(feet), velocity, List.of(), false, 0).displacement();
            feet = feet.add(actual);
            if (velocity.y < 0 && supported(mesh, feet)) return feet;
            double x = Math.abs(actual.x - velocity.x) < EPSILON ? velocity.x * .91 : 0;
            double z = Math.abs(actual.z - velocity.z) < EPSILON ? velocity.z * .91 : 0;
            velocity = new Vec3(x, (actual.y - .08) * .98, z);
        }
        throw invalid(id, "landing");
    }

    private static boolean supported(TriangleMesh mesh, Vec3 feet) {
        var body = PLAYER.move(feet);
        return !mesh.overlaps(body) && mesh.sweep(body, new Vec3(0, -.0001, 0)).contact()
                .filter(hit -> hit.normal().y > .7).isPresent();
    }

    private static IOException invalid(int id, String stage) {
        return new IOException("Original Kerwan cable " + id + " lacks its verified " + stage);
    }
}
