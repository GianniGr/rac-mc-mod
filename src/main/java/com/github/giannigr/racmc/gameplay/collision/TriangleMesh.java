package com.github.giannigr.racmc.gameplay.collision;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Immutable, static, two-sided triangle surfaces in Minecraft world coordinates.
 * The mesh has no level, chunk, or asset dependency. Triangle IDs are input indices.
 * Predicates use a contact tolerance of {@code 1e-7} blocks.
 */
public final class TriangleMesh {
    private static final double EPSILON = 1e-7;
    private static final double AXIS_EPSILON = 1e-12;
    private static final int LEAF_SIZE = 8;
    private static final int SLIDE_LIMIT = 4;
    private static final List<Vec3> BOX_AXES = List.of(new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1));

    public record Triangle(Vec3 a, Vec3 b, Vec3 c) {}

    /** One immutable local mesh sampled at its accepted world translation. */
    public record Placed(TriangleMesh mesh, Vec3 origin, AABB bounds) {
        public boolean near(AABB query) {
            return bounds.inflate(1e-5).intersects(query);
        }

        public boolean overlaps(AABB query) {
            return near(query) && mesh.overlaps(query.move(origin.reverse()));
        }

        public Sweep sweep(AABB body, Vec3 step) {
            return mesh.sweep(body.move(origin.reverse()), step);
        }
    }

    /** Candidate IDs have no ordering guarantee. Counts describe only this broad-phase query. */
    public record Nearby(List<Integer> triangleIds, int nodesVisited, int triangleBoundsTested) {}

    /** Surface hit along the closed segment, as a fraction in [0, 1]. Normal opposes the ray. */
    public record RayHit(int triangleId, double fraction, Vec3 point, Vec3 normal) {}

    /** SAT contact normal points out of the obstacle's configuration-space boundary. */
    public record Contact(int triangleId, double fraction, Vec3 normal) {}

    /** An embedded start is reported separately, with no contact or attempted recovery. */
    public record Sweep(boolean embedded, Optional<Contact> contact) {}

    /** Apply steps in order; their sum alone may describe a path that crosses a surface. */
    public record Slide(boolean embedded, List<Vec3> steps, List<Contact> contacts) {}

    private final Face[] faces;
    private final Node root;

    public TriangleMesh(List<Triangle> triangles) {
        faces = new Face[triangles.size()];
        for (int id = 0; id < faces.length; id++) {
            faces[id] = new Face(id, triangles.get(id));
        }
        Face[] ordered = faces.clone();
        root = ordered.length == 0 ? null : build(ordered, 0, ordered.length);
    }

    private TriangleMesh(Face[] faces, Node root) {
        this.faces = faces;
        this.root = root;
    }

    /** Reindex admitted level-local support faces without changing any existing triangle IDs. */
    public TriangleMesh withAdditionalTriangles(List<Triangle> supports) {
        if (supports.isEmpty()) return this;
        var combined = Arrays.copyOf(faces, faces.length + supports.size());
        var appended = new Face[supports.size()];
        for (int i = 0; i < supports.size(); i++) {
            int id = faces.length + i;
            appended[i] = new Face(id, supports.get(i));
            combined[id] = appended[i];
        }
        var addition = build(appended, 0, appended.length);
        return new TriangleMesh(combined, root == null ? addition
                : new Node(root.bounds.minmax(addition.bounds), null, root, addition));
    }

    public int size() {
        return faces.length;
    }

    /** Copies only nearby candidate triangles without composing other moving views. */
    public List<Triangle> triangles(AABB area) {
        return nearby(area).triangleIds().stream().map(this::triangle).toList();
    }

    /** Returns the candidate face by its stable input ID. */
    public Triangle triangle(int id) {
        Face face = faces[id];
        return new Triangle(face.origin, face.origin.add(face.ab), face.origin.add(face.ac));
    }

    Vec3 faceNormal(int triangleId) {
        return faces[triangleId].axes.getFirst().direction;
    }

    /** A sampled segment stays on one face or crosses a complete shared edge of two coplanar faces. */
    boolean followsSurface(RayHit from, RayHit to) {
        if (from.triangleId() == to.triangleId()) return true;
        if (from.normal().dot(to.normal()) < 1 - EPSILON) return false;
        return sharedEdgeCrossing(from, to, from.normal()) != null;
    }

    /** The height of the complete shared edge where a planar support segment crosses it. */
    public Optional<Vec3> floorSeam(RayHit from, RayHit to) {
        if (from.triangleId() == to.triangleId()) return Optional.empty();
        return Optional.ofNullable(sharedEdgeCrossing(from, to, BOX_AXES.get(1)));
    }

    private Vec3 sharedEdgeCrossing(RayHit from, RayHit to, Vec3 normal) {
        var first = faces[from.triangleId()];
        var second = faces[to.triangleId()];
        var shared = new ArrayList<Vec3>(2);
        for (var a : List.of(first.origin, first.origin.add(first.ab), first.origin.add(first.ac))) {
            for (var b : List.of(second.origin, second.origin.add(second.ab), second.origin.add(second.ac))) {
                if (a.distanceToSqr(b) <= EPSILON * EPSILON) {
                    shared.add(a);
                    break;
                }
            }
        }
        if (shared.size() != 2) return null;
        var direction = to.point().subtract(from.point());
        var edge = shared.get(1).subtract(shared.get(0));
        var relative = shared.get(0).subtract(from.point());
        double determinant = direction.cross(edge).dot(normal);
        if (Math.abs(determinant) <= AXIS_EPSILON) return null;
        double alongSample = relative.cross(edge).dot(normal) / determinant;
        double alongEdge = relative.cross(direction).dot(normal) / determinant;
        if (!(alongSample >= -EPSILON && alongSample <= 1 + EPSILON
                && alongEdge >= -EPSILON && alongEdge <= 1 + EPSILON)) return null;
        return shared.getFirst().add(edge.scale(Math.clamp(alongEdge, 0, 1)));
    }

    public Nearby nearby(AABB bounds) {
        requireFinite(bounds);
        Query query = new Query();
        if (root != null) {
            visit(root, bounds, query);
        }
        return new Nearby(List.copyOf(query.ids), query.nodesVisited, query.triangleBoundsTested);
    }

    /**
     * Whether a triangle crosses the open interior of a positive-volume box.
     * Touching is permitted. This surface test does not classify the inside of a closed mesh.
     */
    public boolean overlaps(AABB box) {
        Box shape = boxShape(box);
        for (int id : nearby(box).triangleIds) {
            if (faces[id].overlaps(shape)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Continuous translation of the full axis-aligned box, with no substepping.
     * Tangential motion and starting contact moving away are allowed.
     */
    public Sweep sweep(AABB box, Vec3 displacement) {
        Box shape = boxShape(box);
        requireFinite(displacement);
        Contact first = null;
        for (int id : nearby(box.expandTowards(displacement)).triangleIds) {
            Face face = faces[id];
            if (face.overlaps(shape)) {
                return new Sweep(true, Optional.empty());
            }
            Contact hit = face.sweep(shape, displacement);
            if (hit != null && (first == null || earlier(hit.fraction, id, first.fraction, first.triangleId))) {
                first = hit;
            }
        }
        return new Sweep(false, Optional.ofNullable(first));
    }

    /**
     * Bounded mesh-only stop/slide with up to four sweeps. Unresolved remainder is dropped.
     * Use the ordered steps when coordinating the path with other collision sources.
     */
    public Slide slide(AABB start, Vec3 displacement) {
        List<Vec3> steps = new ArrayList<>();
        List<Contact> contacts = new ArrayList<>();
        AABB box = start;
        Vec3 remaining = displacement;
        for (int iteration = 0; iteration < SLIDE_LIMIT; iteration++) {
            Sweep sweep = sweep(box, remaining);
            if (sweep.embedded) {
                // Discard the whole path on unexpected numerical penetration too.
                return new Slide(true, List.of(), List.of());
            }
            if (sweep.contact.isEmpty()) {
                if (remaining.lengthSqr() > 0) {
                    steps.add(remaining);
                }
                break;
            }
            Contact hit = sweep.contact.get();
            Vec3 advance = remaining.scale(hit.fraction);
            if (advance.lengthSqr() > 0) {
                steps.add(advance);
                box = box.move(advance);
            }
            contacts.add(hit);
            remaining = remaining.subtract(advance);
            remaining = remaining.subtract(hit.normal.scale(remaining.dot(hit.normal)));
            if (remaining.lengthSqr() <= EPSILON * EPSILON) {
                break;
            }
        }
        return new Slide(false, List.copyOf(steps), List.copyOf(contacts));
    }

    /** Nearest two-sided triangle hit. Zero-length and coplanar rays miss. */
    public Optional<RayHit> clip(Vec3 from, Vec3 to) {
        return clipFaces(from, to, 0, faces.length, false);
    }

    /** Nearest two-sided hit whose oriented normal passes the filter. */
    public Optional<RayHit> clip(Vec3 from, Vec3 to, Predicate<Vec3> normalFilter) {
        return clipFaces(from, to, 0, faces.length, false, normalFilter);
    }

    /** Nearest front-face hit, using the winding preserved by the original terrain decoder. */
    Optional<RayHit> clipFront(Vec3 from, Vec3 to) {
        return clipFaces(from, to, 0, faces.length, true);
    }

    Optional<RayHit> clipFaces(Vec3 from, Vec3 to, int firstFace, int endFace, boolean frontOnly) {
        return clipFaces(from, to, firstFace, endFace, frontOnly, null);
    }

    private Optional<RayHit> clipFaces(Vec3 from, Vec3 to, int firstFace, int endFace, boolean frontOnly,
                                      Predicate<Vec3> normalFilter) {
        requireFinite(from);
        requireFinite(to);
        Vec3 displacement = to.subtract(from);
        double length = displacement.length();
        if (length == 0) {
            return Optional.empty();
        }
        Vec3 direction = displacement.scale(1 / length);
        RayHit first = null;
        for (int id : nearby(new AABB(from, to)).triangleIds) {
            if (id < firstFace || id >= endFace) continue;
            Face face = faces[id];
            Vec3 normal = face.axes.getFirst().direction;
            double facing = normal.dot(direction);
            if (frontOnly && facing >= 0) continue;
            double distance = face.rayDistance(from, direction, length);
            if (!Double.isNaN(distance)) {
                double fraction = distance / length;
                if (first == null || earlier(fraction, id, first.fraction, first.triangleId)) {
                    if (facing > 0) {
                        normal = normal.reverse();
                    }
                    if (normalFilter == null || normalFilter.test(normal)) {
                        first = new RayHit(id, fraction, from.add(direction.scale(distance)), normal);
                    }
                }
            }
        }
        return Optional.ofNullable(first);
    }

    private static boolean earlier(double fraction, int id, double previousFraction, int previousId) {
        return fraction < previousFraction || (fraction == previousFraction && id < previousId);
    }

    private static Node build(Face[] ordered, int from, int to) {
        AABB bounds = ordered[from].bounds;
        for (int index = from + 1; index < to; index++) {
            bounds = bounds.minmax(ordered[index].bounds);
        }
        if (to - from <= LEAF_SIZE) {
            return new Node(bounds, Arrays.copyOfRange(ordered, from, to), null, null);
        }
        Vec3 extent = new Vec3(bounds.getXsize(), bounds.getYsize(), bounds.getZsize());
        Vec3 axis = BOX_AXES.stream().max(Comparator.comparingDouble(extent::dot)).orElseThrow();
        Arrays.sort(ordered, from, to, Comparator.comparingDouble(face -> face.bounds.getCenter().dot(axis)));
        int middle = (from + to) / 2;
        return new Node(bounds, null, build(ordered, from, middle), build(ordered, middle, to));
    }

    private static void visit(Node node, AABB bounds, Query query) {
        query.nodesVisited++;
        if (!boundsMeet(bounds, node.bounds)) {
            return;
        }
        if (node.leaf != null) {
            for (Face face : node.leaf) {
                query.triangleBoundsTested++;
                if (boundsMeet(bounds, face.bounds)) {
                    query.ids.add(face.id);
                }
            }
        } else {
            visit(node.left, bounds, query);
            visit(node.right, bounds, query);
        }
    }

    private static boolean boundsMeet(AABB a, AABB b) {
        // A triangle or ray bounds can have zero thickness along one or more axes.
        return a.minX <= b.maxX + EPSILON && b.minX <= a.maxX + EPSILON
                && a.minY <= b.maxY + EPSILON && b.minY <= a.maxY + EPSILON
                && a.minZ <= b.maxZ + EPSILON && b.minZ <= a.maxZ + EPSILON;
    }

    private static Box boxShape(AABB box) {
        requireFinite(box);
        Vec3 half = new Vec3(box.getXsize() * .5, box.getYsize() * .5, box.getZsize() * .5);
        if (half.x <= EPSILON || half.y <= EPSILON || half.z <= EPSILON) {
            throw new IllegalArgumentException("Expected a positive-volume collision box");
        }
        return new Box(box.getCenter(), half);
    }

    private static void requireFinite(AABB bounds) {
        requireFinite(new Vec3(bounds.minX, bounds.minY, bounds.minZ));
        requireFinite(new Vec3(bounds.maxX, bounds.maxY, bounds.maxZ));
    }

    private static void requireFinite(Vec3 vector) {
        if (!Double.isFinite(vector.x) || !Double.isFinite(vector.y) || !Double.isFinite(vector.z)) {
            throw new IllegalArgumentException("Expected finite world coordinates");
        }
    }

    private record Node(AABB bounds, Face[] leaf, Node left, Node right) {}

    private static final class Query {
        private final List<Integer> ids = new ArrayList<>();
        private int nodesVisited;
        private int triangleBoundsTested;
    }

    private record Box(Vec3 center, Vec3 half) {
        double radius(Vec3 axis) {
            return half.x * Math.abs(axis.x) + half.y * Math.abs(axis.y) + half.z * Math.abs(axis.z);
        }
    }

    private record Axis(Vec3 direction, double min, double max) {
        static Axis project(Vec3 direction, Vec3 ab, Vec3 ac) {
            double b = direction.dot(ab);
            double c = direction.dot(ac);
            return new Axis(direction, Math.min(0, Math.min(b, c)), Math.max(0, Math.max(b, c)));
        }
    }

    private static final class Face {
        private final int id;
        private final Vec3 origin;
        private final Vec3 ab;
        private final Vec3 ac;
        private final AABB bounds;
        private final List<Axis> axes;

        Face(int id, Triangle triangle) {
            this.id = id;
            requireFinite(triangle.a);
            requireFinite(triangle.b);
            requireFinite(triangle.c);
            origin = triangle.a;
            ab = triangle.b.subtract(origin);
            ac = triangle.c.subtract(origin);
            bounds = new AABB(origin, triangle.b).minmax(new AABB(origin, triangle.c));

            Vec3 normal = ab.cross(ac);
            double area = normal.length();
            if (area <= AXIS_EPSILON) {
                throw new IllegalArgumentException("Degenerate triangle " + id);
            }
            // SAT for a triangle and axis-aligned box: face normals and every edge cross product.
            List<Axis> projected = new ArrayList<>(13);
            projected.add(Axis.project(normal.scale(1 / area), ab, ac));
            for (Vec3 boxAxis : BOX_AXES) {
                projected.add(Axis.project(boxAxis, ab, ac));
                for (Vec3 edge : List.of(ab, ac, ac.subtract(ab))) {
                    Vec3 cross = boxAxis.cross(edge);
                    double length = cross.length();
                    if (length > AXIS_EPSILON) {
                        projected.add(Axis.project(cross.scale(1 / length), ab, ac));
                    }
                }
            }
            axes = List.copyOf(projected);
        }

        boolean overlaps(Box box) {
            Vec3 center = box.center.subtract(origin);
            for (Axis axis : axes) {
                double projection = center.dot(axis.direction);
                double radius = box.radius(axis.direction);
                if (projection <= axis.min - radius + EPSILON || projection >= axis.max + radius - EPSILON) {
                    return false;
                }
            }
            return true;
        }

        Contact sweep(Box box, Vec3 displacement) {
            Vec3 center = box.center.subtract(origin);
            double entry = Double.NEGATIVE_INFINITY;
            double exit = Double.POSITIVE_INFINITY;
            double interiorEntry = Double.NEGATIVE_INFINITY;
            double interiorExit = Double.POSITIVE_INFINITY;
            Vec3 normal = null;
            for (Axis axis : axes) {
                double projection = center.dot(axis.direction);
                double radius = box.radius(axis.direction);
                double low = axis.min - radius - projection;
                double high = axis.max + radius - projection;
                double speed = displacement.dot(axis.direction);
                if (Math.abs(speed) <= AXIS_EPSILON) {
                    if (low >= -EPSILON || high <= EPSILON) {
                        return null;
                    }
                    continue;
                }
                double near = Math.min(low / speed, high / speed);
                double far = Math.max(low / speed, high / speed);
                if (near > entry) {
                    entry = near;
                    normal = speed > 0 ? axis.direction.reverse() : axis.direction;
                }
                exit = Math.min(exit, far);
                double margin = EPSILON / Math.abs(speed);
                interiorEntry = Math.max(interiorEntry, near + margin);
                interiorExit = Math.min(interiorExit, far - margin);
            }
            // Require an open interval of penetration, so an edge-only graze cannot snag.
            // The interval can begin past t=1 at exact endpoint contact; that contact still counts.
            if (normal == null || exit <= 0 || entry > 1 || interiorExit <= Math.max(0, interiorEntry)) {
                return null;
            }
            return new Contact(id, Math.max(0, entry), normal);
        }

        double rayDistance(Vec3 from, Vec3 direction, double length) {
            Vec3 cross = direction.cross(ac);
            double determinant = ab.dot(cross);
            if (Math.abs(direction.dot(axes.getFirst().direction)) <= AXIS_EPSILON) {
                return Double.NaN;
            }
            Vec3 offset = from.subtract(origin);
            double u = offset.dot(cross) / determinant;
            Vec3 side = offset.cross(ab);
            double v = direction.dot(side) / determinant;
            double distance = ac.dot(side) / determinant;
            if (u < -AXIS_EPSILON || v < -AXIS_EPSILON || u + v > 1 + AXIS_EPSILON
                    || distance < -EPSILON || distance > length + EPSILON) {
                return Double.NaN;
            }
            return Math.clamp(distance, 0, length);
        }
    }
}
