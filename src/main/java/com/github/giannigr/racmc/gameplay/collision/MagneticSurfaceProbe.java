package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.RayHit;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.Direction.Axis;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Read-only support observation from a caller-owned, already admitted collision snapshot. */
public final class MagneticSurfaceProbe {
    static final double EPSILON = 1e-7;
    private static final double TIE_DISTANCE = 1e-6;
    private static final double FRONT_EPSILON = 1e-8;

    /**
     * Use one instance per live admission and replace it on invalidation, even for identical bytes.
     * Neither a matching geometry hash nor a matching triangle index can renew a contact.
     */
    public record Admission(Rac1StaticCollision.Result collision) {
        public Admission {
            Objects.requireNonNull(collision);
        }
    }

    /**
     * A coherent, read-only view for one query. A null admission means unavailable. The coverage test
     * must affirm that the entire queried bounds and all collision sources are available without loading
     * chunks. Placed meshes are fixed for the query; supply enclosing occupied boxes for any foreign
     * geometry changing position during the proposed step. Native solids and entity blockers are volumes.
     */
    public record Scene(Admission admission, Predicate<AABB> covered, List<TriangleMesh.Placed> placed,
                        List<AABB> occupied) {
        public Scene {
            Objects.requireNonNull(covered);
            placed = List.copyOf(placed);
            occupied = List.copyOf(occupied);
            for (AABB box : occupied) {
                if (!finite(new Vec3(box.minX, box.minY, box.minZ))
                        || !finite(new Vec3(box.maxX, box.maxY, box.maxZ))
                        || box.getXsize() <= 0 || box.getYsize() <= 0 || box.getZsize() <= 0) {
                    throw new IllegalArgumentException("Expected a finite occupied volume");
                }
            }
        }

        TriangleMesh mesh() {
            return admission.collision().mesh();
        }
    }

    public enum Status { CONTACT, MISSING, BLOCKED, AMBIGUOUS, UNAVAILABLE }

    public record Contact(Admission admission, RayHit hit, int rawSurfaceByte) {}

    public record Observation(Status status, Optional<Contact> contact) {
        private Observation(Status status) {
            this(status, Optional.empty());
        }
    }

    private MagneticSurfaceProbe() {}

    /** Two-sided physical hits occlude; only an unambiguous baked front face can support. */
    public static Observation clip(Scene scene, Vec3 from, Vec3 to) {
        if (!finite(from) || !finite(to)) throw new IllegalArgumentException("Expected finite probe endpoints");
        Vec3 delta = to.subtract(from);
        double length = delta.length();
        if (!Double.isFinite(length) || length <= EPSILON) {
            throw new IllegalArgumentException("Expected a finite positive probe length");
        }
        AABB rayBounds = new AABB(from, to).inflate(TIE_DISTANCE);
        if (scene.admission() == null || !scene.covered().test(rayBounds)) {
            return new Observation(Status.UNAVAILABLE);
        }

        var mesh = scene.mesh();
        var nearest = mesh.clip(from, to);
        Vec3 direction = delta.scale(1 / length);
        double limit = nearest.map(hit -> Math.min(length, hit.fraction() * length + TIE_DISTANCE)).orElse(length);
        Vec3 tieEnd = limit < length ? from.add(direction.scale(limit)) : to;
        if (foreignOnRay(scene, from, tieEnd, new AABB(from, tieEnd).inflate(EPSILON))) {
            return new Observation(Status.BLOCKED);
        }
        // The ordinary ray has no unique hit on a coplanar segment. Hold if such a face is in the way.
        if (coplanarOnRay(mesh, from, tieEnd)) return new Observation(Status.AMBIGUOUS);
        if (nearest.isEmpty()) return new Observation(Status.MISSING);
        RayHit first = nearest.get();

        // Inspect every co-nearest physical face, including appended and back-facing faces.
        var tied = new ArrayList<RayHit>();
        AABB tieBounds = new AABB(first.point(), first.point()).inflate(TIE_DISTANCE);
        for (int id : mesh.nearby(tieBounds).triangleIds()) {
            mesh.clipFaces(from, to, id, id + 1, false)
                    .filter(hit -> Math.abs(hit.fraction() - first.fraction()) * length <= TIE_DISTANCE)
                    .ifPresent(tied::add);
        }
        int raw = magneticByte(scene, first.triangleId(), direction);
        if (tied.size() != 1 && !sameSurface(scene, first, raw, direction, tied)) {
            return new Observation(Status.AMBIGUOUS);
        }
        if (raw < 0) return new Observation(Status.BLOCKED);
        return new Observation(Status.CONTACT, Optional.of(new Contact(scene.admission(), first, raw)));
    }

    private static int magneticByte(Scene scene, int id, Vec3 direction) {
        var collision = scene.admission().collision();
        if (id >= collision.bakedSolidCount() || scene.mesh().faceNormal(id).dot(direction) >= -FRONT_EPSILON) {
            return -1;
        }
        int raw = collision.solidSurfaceTypes().get(id);
        return raw >= 0 && raw <= 255 && (raw & 31) == 2 ? raw : -1;
    }

    private static boolean sameSurface(Scene scene, RayHit first, int raw, Vec3 direction, List<RayHit> tied) {
        if (raw < 0 || tied.size() != 2) return false;
        RayHit other = tied.get(0).triangleId() == first.triangleId() ? tied.get(1) : tied.get(0);
        if (magneticByte(scene, other.triangleId(), direction) != raw
                || other.normal().distanceToSqr(first.normal()) > EPSILON * EPSILON) return false;
        Edge edge = sharedEdge(scene.mesh().triangle(first.triangleId()), scene.mesh().triangle(other.triangleId()));
        return edge != null && edge.containsInterior(first.point()) && edge.containsInterior(other.point());
    }

    /** An oppositely wound, complete common edge; even a tiny actual gap is not a seam. */
    static Edge sharedEdge(Triangle first, Triangle second) {
        var a = List.of(first.a(), first.b(), first.c());
        var b = List.of(second.a(), second.b(), second.c());
        if (a.stream().allMatch(b::contains)) return null;
        for (int i = 0; i < 3; i++) {
            Vec3 start = a.get(i);
            Vec3 end = a.get((i + 1) % 3);
            for (int j = 0; j < 3; j++) {
                if (start.distanceToSqr(b.get((j + 1) % 3)) == 0 && end.distanceToSqr(b.get(j)) == 0) {
                    return new Edge(start, end);
                }
            }
        }
        return null;
    }

    record Edge(Vec3 start, Vec3 end) {
        boolean containsInterior(Vec3 point) {
            Vec3 edge = end.subtract(start);
            Vec3 offset = point.subtract(start);
            double fraction = offset.dot(edge) / edge.lengthSqr();
            return fraction > 0 && fraction < 1
                    && offset.distanceToSqr(edge.scale(fraction)) <= EPSILON * EPSILON;
        }
    }

    private static boolean foreignOnRay(Scene scene, Vec3 from, Vec3 to, AABB bounds) {
        for (var placed : scene.placed()) {
            if (!placed.near(bounds)) continue;
            Vec3 localFrom = from.subtract(placed.origin());
            Vec3 localTo = to.subtract(placed.origin());
            if (placed.mesh().clip(localFrom, localTo).isPresent()
                    || coplanarOnRay(placed.mesh(), localFrom, localTo)) return true;
        }
        for (AABB box : scene.occupied()) {
            if (meetsVolume(box, from, to)) return true;
        }
        return false;
    }

    private static boolean coplanarOnRay(TriangleMesh mesh, Vec3 from, Vec3 to) {
        for (int id : mesh.nearby(new AABB(from, to)).triangleIds()) {
            Triangle face = mesh.triangle(id);
            Vec3 normal = mesh.faceNormal(id);
            if (Math.abs(from.subtract(face.a()).dot(normal)) <= EPSILON
                    && Math.abs(to.subtract(face.a()).dot(normal)) <= EPSILON
                    && meetsInPlane(face, normal, from, to)) return true;
        }
        return false;
    }

    private static boolean meetsInPlane(Triangle face, Vec3 normal, Vec3 from, Vec3 to) {
        var points = List.of(face.a(), face.b(), face.c());
        double enter = 0;
        double exit = 1;
        for (int i = 0; i < 3; i++) {
            Vec3 vertex = points.get(i);
            Vec3 inward = normal.cross(points.get((i + 1) % 3).subtract(vertex));
            double tolerance = EPSILON * inward.length();
            double start = inward.dot(from.subtract(vertex)) + tolerance;
            double end = inward.dot(to.subtract(vertex)) + tolerance;
            if (start < 0 && end < 0) return false;
            if (start < 0) enter = Math.max(enter, start / (start - end));
            if (end < 0) exit = Math.min(exit, start / (start - end));
            if (enter > exit) return false;
        }
        return true;
    }

    private static boolean meetsVolume(AABB box, Vec3 from, Vec3 to) {
        double enter = 0;
        double exit = 1;
        for (Axis axis : Axis.values()) {
            double origin = from.get(axis);
            double delta = to.get(axis) - origin;
            double low = box.min(axis) - origin;
            double high = box.max(axis) - origin;
            if (delta == 0) {
                if (low > 0 || high < 0) return false;
                continue;
            }
            enter = Math.max(enter, Math.min(low / delta, high / delta));
            exit = Math.min(exit, Math.max(low / delta, high / delta));
            if (enter > exit) return false;
        }
        return true;
    }

    static boolean finite(Vec3 vector) {
        return Double.isFinite(vector.x) && Double.isFinite(vector.y) && Double.isFinite(vector.z);
    }
}
