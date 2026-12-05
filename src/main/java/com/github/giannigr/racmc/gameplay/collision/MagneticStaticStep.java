package com.github.giannigr.racmc.gameplay.collision;

import static com.github.giannigr.racmc.gameplay.collision.MagneticSurfaceProbe.EPSILON;

import com.github.giannigr.racmc.gameplay.collision.MagneticSurfaceProbe.Contact;
import com.github.giannigr.racmc.gameplay.collision.MagneticSurfaceProbe.Observation;
import com.github.giannigr.racmc.gameplay.collision.MagneticSurfaceProbe.Scene;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.RayHit;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.gameplay.collision.YawClearance.Arc;
import com.github.giannigr.racmc.gameplay.collision.YawClearance.Hull;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Pure, bounded fit of an independent oriented box to one or two static magnetic faces. */
public final class MagneticStaticStep {
    private static final Vec3 WORLD_RIGHT = new Vec3(1, 0, 0);
    private static final Vec3 WORLD_UP = new Vec3(0, 1, 0);
    private static final double FLOOR_UP = Math.cos(Math.toRadians(50));
    private static final double PROBE_LIFT = .025;
    private static final double MAX_SNAP = .25;
    private static final double MAX_TRAVEL = 2;
    private static final double MAX_BODY_RADIUS = 4;

    /** Facts supplied by the authority for this attempt. Possession alone is not worn item 28. */
    public record Eligibility(boolean modeAllows, boolean item28Worn, boolean nearGround) {}

    /** The box is supplied separately in sole-relative coordinates: right, up, right cross up. */
    public record Pose(Vec3 sole, Vec3 up, Vec3 right) {
        public Pose {
            if (!MagneticSurfaceProbe.finite(sole) || !unit(up) || !unit(right)
                    || Math.abs(up.dot(right)) > EPSILON) {
                throw new IllegalArgumentException("Expected a finite orthonormal surface pose");
            }
            up = normalise(up);
            right = normalise(right.subtract(up.scale(right.dot(up))));
        }

        private Pose at(Vec3 position) {
            return new Pose(position, up, right);
        }

        private Vec3 worldOffset(Vec3 local) {
            return right.scale(local.x).add(up.scale(local.y)).add(right.cross(up).scale(local.z));
        }
    }

    /** Issued only by a successful checked fit. Valid only for its admission and actor pose. */
    public static final class State {
        private final Pose pose;
        private final Contact contact;

        private State(Pose pose, Contact contact) {
            this.pose = pose;
            this.contact = contact;
        }

        public Pose pose() { return pose; }
        public Contact contact() { return contact; }
    }

    public enum Status { FITTED, INELIGIBLE, UNAVAILABLE, STALE, NO_SUPPORT, UNFITTED, BLOCKED }

    /**
     * Ordered checked poses, including the start. Intervals either translate with a fixed basis
     * or take the shortest rotation about a fixed sole. Use the complete path or none of it.
     */
    public record Fit(State state, List<Pose> path) {
        public Fit {
            path = List.copyOf(path);
        }
    }

    /** A failed attempt carries no updated pose or contact. Discard history after loss of eligibility. */
    public record Attempt(Status status, Optional<Fit> fit) {
        private Attempt(Status status) {
            this(status, Optional.empty());
        }
    }

    private MagneticStaticStep() {}

    /** Fresh entry uses only world down, from an upright near-ground pose. */
    public static Attempt acquire(Scene scene, Eligibility gear, Pose start, AABB body) {
        if (!gear.modeAllows() || !gear.item28Worn() || !gear.nearGround()) {
            return new Attempt(Status.INELIGIBLE);
        }
        if (start.up().distanceToSqr(WORLD_UP) > EPSILON * EPSILON) return new Attempt(Status.UNFITTED);
        Observation observed = down(scene, start.sole(), WORLD_UP);
        if (observed.contact().isEmpty()) return rejected(observed);
        Contact contact = observed.contact().get();
        RayHit hit = contact.hit();
        if (hit.normal().y < FLOOR_UP || !below(start.sole(), hit, WORLD_UP)) {
            return new Attempt(Status.NO_SUPPORT);
        }

        Pose planted = start.at(hit.point());
        Pose fitted = align(planted, hit.normal());
        return finish(scene, body, contact, List.of(start, planted, fitted));
    }

    /**
     * Check a nearby requested sole using its proposed local-down direction. The probe direction
     * can look around a corner; only a continuous path from current support can authorize it.
     * The fitted frame comes from the actual face normal and transports the initial heading.
     */
    public static Attempt advance(Scene scene, Eligibility gear, State current, AABB body,
                                  Vec3 requestedSole, Vec3 proposedUp) {
        if (!gear.modeAllows() || !gear.item28Worn()) return new Attempt(Status.INELIGIBLE);
        if (scene.admission() == null) return new Attempt(Status.UNAVAILABLE);
        if (current.contact().admission() != scene.admission()) return new Attempt(Status.STALE);

        Pose start = current.pose();
        if (!unit(proposedUp) || !MagneticSurfaceProbe.finite(requestedSole)
                || start.sole().distanceToSqr(requestedSole) > MAX_TRAVEL * MAX_TRAVEL) {
            return new Attempt(Status.UNFITTED);
        }
        Observation before = down(scene, start.sole(), start.up());
        if (before.contact().isEmpty()) return rejected(before);
        RayHit first = before.contact().get().hit();
        if (first.triangleId() != current.contact().hit().triangleId()
                || first.point().distanceToSqr(start.sole()) > EPSILON * EPSILON) {
            return new Attempt(Status.STALE);
        }
        Observation after = down(scene, requestedSole, proposedUp);
        if (after.contact().isEmpty()) return rejected(after);
        Contact next = after.contact().get();
        RayHit last = next.hit();
        if (!below(requestedSole, last, proposedUp)) return new Attempt(Status.NO_SUPPORT);

        if (first.triangleId() == last.triangleId()) {
            return finish(scene, body, next, List.of(start, start.at(last.point())));
        }
        // Antiparallel normals do not define a unique shortest turn.
        if (first.normal().dot(last.normal()) <= -1 + EPSILON) return new Attempt(Status.UNFITTED);
        Vec3 seam = crossing(scene.mesh(), first, last);
        if (seam == null || start.sole().distanceTo(seam) + seam.distanceTo(last.point()) > MAX_TRAVEL) {
            return new Attempt(Status.UNFITTED);
        }
        AABB seamBounds = new AABB(seam, seam).inflate(EPSILON);
        if (!scene.covered().test(seamBounds)) return new Attempt(Status.UNAVAILABLE);
        for (int id : scene.mesh().nearby(seamBounds).triangleIds()) {
            if (id != first.triangleId() && id != last.triangleId()
                    && containsPoint(scene.mesh().triangle(id), scene.mesh().faceNormal(id), seam)) {
                return new Attempt(Status.UNFITTED);
            }
        }

        Pose edgeStart = start.at(seam);
        Pose edgeEnd = align(edgeStart, last.normal());
        return finish(scene, body, next, List.of(start, edgeStart, edgeEnd, edgeEnd.at(last.point())));
    }

    private static Observation down(Scene scene, Vec3 sole, Vec3 up) {
        return MagneticSurfaceProbe.clip(scene, sole.add(up.scale(PROBE_LIFT)), sole.subtract(up.scale(MAX_SNAP)));
    }

    private static boolean below(Vec3 sole, RayHit hit, Vec3 up) {
        return hit.point().subtract(sole).dot(up) <= EPSILON;
    }

    private static Attempt rejected(Observation observation) {
        return new Attempt(switch (observation.status()) {
            case UNAVAILABLE -> Status.UNAVAILABLE;
            case MISSING -> Status.NO_SUPPORT;
            case BLOCKED, AMBIGUOUS -> Status.BLOCKED;
            case CONTACT -> throw new IllegalArgumentException("Expected a failed observation");
        });
    }

    private static Vec3 crossing(TriangleMesh mesh, RayHit first, RayHit last) {
        var edge = MagneticSurfaceProbe.sharedEdge(mesh.triangle(first.triangleId()), mesh.triangle(last.triangleId()));
        if (edge == null) return null;
        Vec3 along = normalise(edge.end().subtract(edge.start()));
        double turn = Math.atan2(along.dot(first.normal().cross(last.normal())), first.normal().dot(last.normal()));
        // Unfold the destination around the shared edge and intersect the straight surface path with it.
        Vec3 across = along.cross(first.normal());
        Vec3 from = first.point().subtract(edge.start());
        Vec3 to = rotate(last.point().subtract(edge.start()), along, -turn);
        double fromSide = from.dot(across);
        double toSide = to.dot(across);
        if (Math.abs(toSide - fromSide) <= EPSILON || fromSide * toSide > 0) return null;
        double alongEdge = from.lerp(to, fromSide / (fromSide - toSide)).dot(along);
        double edgeLength = edge.start().distanceTo(edge.end());
        return alongEdge > EPSILON && alongEdge < edgeLength - EPSILON
                ? edge.start().add(along.scale(alongEdge)) : null;
    }

    private static boolean containsPoint(Triangle triangle, Vec3 normal, Vec3 point) {
        if (Math.abs(point.subtract(triangle.a()).dot(normal)) > EPSILON) return false;
        return insideEdge(triangle.a(), triangle.b(), normal, point)
                && insideEdge(triangle.b(), triangle.c(), normal, point)
                && insideEdge(triangle.c(), triangle.a(), normal, point);
    }

    private static boolean insideEdge(Vec3 from, Vec3 to, Vec3 normal, Vec3 point) {
        Vec3 edge = to.subtract(from);
        return edge.cross(point.subtract(from)).dot(normal) >= -EPSILON * edge.length();
    }

    private static Pose align(Pose start, Vec3 up) {
        Vec3 cross = start.up().cross(up);
        Vec3 right = start.right();
        if (cross.lengthSqr() > 0) {
            right = rotate(right, normalise(cross), Math.atan2(cross.length(), start.up().dot(up)));
        }
        return new Pose(start.sole(), up, right);
    }

    private static Attempt finish(Scene scene, AABB body, Contact contact, List<Pose> path) {
        if (!(body.getXsize() > EPSILON && body.getYsize() > EPSILON && body.getZsize() > EPSILON
                && body.minY >= 0 && body.minX <= 0 && body.maxX >= 0 && body.minZ <= 0 && body.maxZ >= 0)) {
            return new Attempt(Status.UNFITTED);
        }
        Hull localBody = Hull.ofBox(body);
        double radius = localBody.points().stream().mapToDouble(Vec3::length).max().orElseThrow();
        if (!(radius <= MAX_BODY_RADIUS)) return new Attempt(Status.UNFITTED);

        Pose end = path.getLast();
        Observation check = down(scene, end.sole(), end.up());
        if (check.contact().isEmpty()) return rejected(check);
        if (check.contact().get().hit().triangleId() != contact.hit().triangleId()
                || check.contact().get().hit().point().distanceToSqr(end.sole()) > EPSILON * EPSILON) {
            return new Attempt(Status.UNFITTED);
        }
        for (int i = 1; i < path.size(); i++) {
            Pose from = path.get(i - 1);
            Pose to = path.get(i);
            // Every point of the body stays within this radius of the translating or fixed sole.
            AABB bounds = new AABB(from.sole(), to.sole()).inflate(radius + EPSILON);
            if (!scene.covered().test(bounds)) return new Attempt(Status.UNAVAILABLE);
            if (!new Sweep(from, to, localBody).clear(scene, bounds)) return new Attempt(Status.BLOCKED);
        }
        return new Attempt(Status.FITTED, Optional.of(new Fit(new State(end, check.contact().get()), path)));
    }

    private static boolean unit(Vec3 direction) {
        return MagneticSurfaceProbe.finite(direction) && Math.abs(direction.lengthSqr() - 1) <= EPSILON;
    }

    private static Vec3 normalise(Vec3 direction) {
        return direction.scale(1 / direction.length());
    }

    private static Vec3 rotate(Vec3 vector, Vec3 axis, double radians) {
        double cosine = Math.cos(radians);
        return vector.scale(cosine).add(axis.cross(vector).scale(Math.sin(radians)))
                .add(axis.scale(axis.dot(vector) * (1 - cosine)));
    }

    private static final class Sweep {
        private final Pose basis;
        private final Arc body;

        Sweep(Pose from, Pose to, Hull localBody) {
            Vec3 axis = from.up().cross(to.up());
            double angle = Math.atan2(axis.length(), from.up().dot(to.up()));
            // Express the arbitrary seam axis as Y, so the existing interval arc test applies.
            basis = angle == 0 ? new Pose(from.sole(), WORLD_UP, WORLD_RIGHT)
                    : new Pose(from.sole(), normalise(axis), from.up());
            Hull start = transform(localBody, vector -> local(from.worldOffset(vector)));
            body = angle == 0 ? Arc.fixed(extrude(start, local(to.sole().subtract(from.sole()))))
                    : new Arc(start, Vec3.ZERO, angle);
        }

        private Vec3 local(Vec3 worldOffset) {
            return new Vec3(worldOffset.dot(basis.right()), worldOffset.dot(basis.up()),
                    worldOffset.dot(basis.right().cross(basis.up())));
        }

        boolean clear(Scene scene, AABB bounds) {
            if (!clearMesh(scene.mesh(), Vec3.ZERO, bounds)) return false;
            for (var placed : scene.placed()) {
                if (placed.near(bounds) && !clearMesh(placed.mesh(), placed.origin(), bounds)) return false;
            }
            for (AABB box : scene.occupied()) {
                if (box.intersects(bounds) && !clearHull(transform(Hull.ofBox(box.move(basis.sole().reverse())), this::local))) {
                    return false;
                }
            }
            return true;
        }

        private boolean clearMesh(TriangleMesh mesh, Vec3 origin, AABB bounds) {
            for (Triangle face : mesh.triangles(bounds.move(origin.reverse()))) {
                Vec3 offset = origin.subtract(basis.sole());
                Triangle transformed = new Triangle(local(face.a().add(offset)), local(face.b().add(offset)),
                        local(face.c().add(offset)));
                if (!clearHull(Hull.ofTriangles(List.of(transformed)))) return false;
            }
            return true;
        }

        private boolean clearHull(Hull obstacle) {
            return YawClearance.disjoint(body, Arc.fixed(obstacle));
        }

        private static Hull transform(Hull hull, UnaryOperator<Vec3> transform) {
            return new Hull(hull.points().stream().map(transform).toList(), hull.edges().stream().map(transform).toList(),
                    hull.normals().stream().map(transform).toList());
        }

        /** The box translated on a line fills exactly the convex hull of its two endpoint boxes. */
        private static Hull extrude(Hull start, Vec3 travel) {
            if (travel.lengthSqr() == 0) return start;
            List<Vec3> points = new ArrayList<>(start.points());
            start.points().forEach(point -> points.add(point.add(travel)));
            List<Vec3> edges = new ArrayList<>(start.edges());
            edges.add(travel);
            List<Vec3> normals = new ArrayList<>(start.normals());
            start.edges().forEach(edge -> normals.add(edge.cross(travel)));
            return new Hull(points, edges, normals);
        }
    }
}
