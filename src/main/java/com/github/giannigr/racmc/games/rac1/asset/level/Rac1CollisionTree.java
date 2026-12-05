package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.*;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Bounded Z/Y/X cell decoder; the retail cell index is replaced by TriangleMesh's spatial index. */
final class Rac1CollisionTree {
    private static final int MAX_TABLE_ENTRIES = 256; // The retail lookup addresses [0, 1024) in 4-unit cells.
    private static final int MAX_VISITED_ENTRIES = 2_000_000;
    private static final int MAX_CELLS = 65_536;
    private static final int MAX_SPLITS = 1_000_000;
    private static final int MAX_UNIQUE = 250_000;
    private static final int HERO_HEADER = 16;
    private static final int VERTEX_SCALE = 64;

    private final ByteBuffer tree;
    private final Rac1CollisionProfile profile;
    private final AABB region;
    private final TreeMap<Integer, Span> spans = new TreeMap<>();
    private final Set<FaceKey> seen = new HashSet<>();
    private final Map<Integer, Integer> types = new HashMap<>();
    private final List<Triangle> solid = new ArrayList<>();
    private final List<Integer> solidTypes = new ArrayList<>();
    private final List<Rac1StaticCollision.WaterFace> water = new ArrayList<>();
    private final List<Rac1StaticCollision.ContactFace> contacts = new ArrayList<>();
    private final MessageDigest digest = newDigest();
    private final ByteBuffer hashFace = ByteBuffer.allocate(2 + 9 * Double.BYTES);
    private int visitedEntries, cells, faces, quads, degenerateSplits;
    private AABB solidBounds;

    private Rac1CollisionTree(ByteBuffer tree, Rac1CollisionProfile profile, AABB region) {
        this.tree = tree;
        this.profile = profile;
        this.region = region;
    }

    static Rac1StaticCollision.Result decode(ByteBuffer block, Rac1CollisionProfile profile)
            throws AssetFormatException, InterruptedIOException {
        return decode(block, profile, null, List.of());
    }

    static Rac1StaticCollision.Result decode(ByteBuffer block, Rac1CollisionProfile profile, AABB region,
            List<Rac1StaticCollision.PlacedFace> placedSolids)
            throws AssetFormatException, InterruptedIOException {
        require(fits(block, 0, 8), "Truncated baked collision header");
        int meshAt = block.getInt(0);
        int heroAt = block.getInt(4);
        int meshEnd = heroAt == 0 ? block.limit() : heroAt;
        require(meshAt >= 8 && (meshAt & 15) == 0 && meshEnd <= block.limit() && meshEnd >= meshAt + 4L,
                "Invalid baked collision tree extent");
        int heroGroups = 0;
        if (heroAt != 0) {
            require((heroAt & 15) == 0 && fits(block, heroAt, HERO_HEADER), "Invalid hero collision header");
            heroGroups = block.getInt(heroAt);
            require(heroGroups >= 0 && fits(block, heroAt, HERO_HEADER + 16L * heroGroups),
                    "Invalid hero collision group count");
        }
        var decoder = new Rac1CollisionTree(slice(block, meshAt, meshEnd - meshAt), profile, region);
        decoder.walk();
        int bakedSolidCount = decoder.solid.size();
        for (var face : placedSolids) {
            require(region != null && decoder.insideRegion(face.triangle()), "Placed collision outside its region");
            decoder.accept(face.triangle(), face.surfaceType(), Role.PLACED_SOLID);
        }
        return decoder.finish(block.limit(), heroGroups, bakedSolidCount);
    }

    private void walk() throws AssetFormatException, InterruptedIOException {
        Node zs = node(0, 2, Part.Z);
        for (int z = 0; z < zs.count; z++) {
            int slab = u16(tree, 4 + z * 2) * 4;
            if (slab == 0) continue;
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedIOException("Baked collision import cancelled");
            }
            Node ys = node(slab, 4, Part.Y);
            for (int y = 0; y < ys.count; y++) {
                int row = tree.getInt(slab + 4 + y * 4);
                if (row == 0) continue;
                Node xs = node(row, 4, Part.X);
                for (int x = 0; x < xs.count; x++) {
                    int pointer = tree.getInt(row + 4 + x * 4);
                    if (pointer != 0) {
                        leaf(pointer, xs.base + x, ys.base + y, zs.base + z);
                    }
                }
            }
        }
    }

    private Node node(int start, int stride, Part part) throws AssetFormatException {
        require((start & 3) == 0 && fits(tree, start, 4), "Invalid collision node offset");
        int base = u16(tree, start);
        int count = u16(tree, start + 2);
        visitedEntries += count;
        require(base <= MAX_TABLE_ENTRIES - count && visitedEntries <= MAX_VISITED_ENTRIES,
                "Invalid collision tree counters");
        claimSpan(start, 4 + stride * count, part);
        return new Node(base, count);
    }

    private void leaf(int pointer, int x, int y, int z) throws AssetFormatException {
        int start = pointer >>> 8;
        int size = (pointer & 0xff) * 16;
        require(++cells <= MAX_CELLS && size != 0 && (start & 15) == 0, "Invalid collision cell pointer");
        claimSpan(start, size, Part.LEAF);
        int faceCount = u16(tree, start);
        int vertexCount = u8(tree, start + 2);
        int quadCount = u8(tree, start + 3);
        int payload = 4 + 4 * (vertexCount + faceCount) + quadCount;
        faces += faceCount;
        quads += quadCount;
        require(quadCount <= faceCount && ((payload + 15) & ~15) == size && faces + quads <= MAX_SPLITS,
                "Invalid collision cell counts or packed size");

        Point[] points = new Point[vertexCount];
        for (int index = 0; index < vertexCount; index++) {
            int word = tree.getInt(start + 4 + index * 4);
            points[index] = new Point(centre(x) + (word << 22 >> 22) * 4,
                    centre(y) + (word << 12 >> 22) * 4, centre(z) + (word >> 20));
        }
        int faceStart = start + 4 + vertexCount * 4;
        int fourthIndex = faceStart + faceCount * 4;
        for (int face = 0; face < faceCount; face++) {
            int at = faceStart + face * 4;
            Point a = point(points, at);
            Point b = point(points, at + 1);
            Point c = point(points, at + 2);
            int type = u8(tree, at + 3);
            // Retail front normal is (corner2 - corner0) × (corner1 - corner0).
            addFace(a, c, b, type);
            if (face < quadCount) {
                addFace(a, point(points, fourthIndex + face), c, type);
            }
        }
    }

    private Point point(Point[] points, int at) throws AssetFormatException {
        int index = u8(tree, at);
        require(index < points.length, "Collision face references a missing vertex");
        return points[index];
    }

    private void claimSpan(int start, int size, Part part) throws AssetFormatException {
        require(fits(tree, start, size), "Collision node or cell extends outside the mesh tree");
        Span span = new Span(start + size, part);
        var previous = spans.floorEntry(start);
        if (previous != null && previous.getKey() == start) {
            require(previous.getValue().equals(span), "Conflicting shared collision tree entry");
            return; // Sharing relative leaf bytes does not share the world-space cell origin.
        }
        var next = spans.ceilingKey(start);
        require((previous == null || previous.getValue().end <= start) && (next == null || span.end <= next),
                "Overlapping collision tree entries");
        spans.put(start, span);
    }

    private void addFace(Point a, Point b, Point c, int type) throws AssetFormatException {
        if (a.collinear(b, c)) {
            degenerateSplits++;
            return;
        }
        FaceKey key = FaceKey.oriented(a, b, c, type);
        if (!seen.add(key)) return;
        require(seen.size() <= MAX_UNIQUE, "Too many unique baked collision faces");
        types.merge(type, 1, Integer::sum);
        boolean isWater = (type & 0x1f) == 0;
        boolean isContact = profile.isContact(type);
        if (!isWater && !isContact && !profile.isSolid(type)) return;

        Triangle triangle = new Triangle(world(key.a), world(key.b), world(key.c));
        if (region == null || insideRegion(triangle)) {
            accept(triangle, type, isWater ? Role.WATER : isContact ? Role.CONTACT : Role.SOLID);
        }
    }

    private boolean insideRegion(Triangle triangle) {
        return region.contains(triangle.a()) && region.contains(triangle.b()) && region.contains(triangle.c());
    }

    private void accept(Triangle triangle, int type, Role role) {
        hashFace.clear().put((byte) role.digestTag).put((byte) type);
        hashPoint(triangle.a());
        hashPoint(triangle.b());
        hashPoint(triangle.c());
        digest.update(hashFace.array());
        if (role == Role.WATER) {
            water.add(new Rac1StaticCollision.WaterFace(triangle, type));
        } else if (role == Role.CONTACT) {
            contacts.add(new Rac1StaticCollision.ContactFace(triangle, type));
        } else {
            solid.add(triangle);
            solidTypes.add(type);
            AABB bounds = new AABB(triangle.a(), triangle.b()).minmax(new AABB(triangle.c(), triangle.c()));
            solidBounds = solidBounds == null ? bounds : solidBounds.minmax(bounds);
        }
    }

    private Vec3 world(Point point) throws AssetFormatException {
        Vec3 transformed = profile.transform().sourceToWorld(point.x / (double) VERTEX_SCALE,
                point.y / (double) VERTEX_SCALE, point.z / (double) VERTEX_SCALE);
        require(Rac1CollisionProfile.Transform.bounded(transformed), "Baked collision outside world coordinate limits");
        return transformed;
    }

    private void hashPoint(Vec3 point) {
        hashFace.putDouble(point.x + 0.0).putDouble(point.y + 0.0).putDouble(point.z + 0.0);
    }

    private Rac1StaticCollision.Result finish(int bytes, int heroGroups, int bakedSolidCount) throws AssetFormatException {
        var census = new Rac1StaticCollision.Census(bytes, cells, faces, quads, degenerateSplits, heroGroups, types);
        try {
            return new Rac1StaticCollision.Result(new TriangleMesh(solid), solidTypes, water, contacts,
                    Optional.ofNullable(solidBounds), HexFormat.of().formatHex(digest.digest()), census,
                    bakedSolidCount, profile.transform().scale());
        } catch (IllegalArgumentException invalid) {
            throw new AssetFormatException("Invalid transformed baked collision mesh", invalid);
        }
    }

    private static MessageDigest newDigest() {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update("rac1-static-collision-v1\0".getBytes(StandardCharsets.US_ASCII));
            return digest;
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static int centre(int cell) {
        return (cell * 4 + 2) * VERTEX_SCALE;
    }

    // Keep the existing per-profile digests: Gold Room placements and Aridia contacts both used tag 2.
    private enum Role {
        WATER(0), SOLID(1), PLACED_SOLID(2), CONTACT(2);

        private final int digestTag;

        Role(int digestTag) {
            this.digestTag = digestTag;
        }
    }

    private enum Part { Z, Y, X, LEAF }
    private record Node(int base, int count) {}
    private record Span(int end, Part part) {}

    private record Point(int x, int y, int z) implements Comparable<Point> {
        @Override public int compareTo(Point other) {
            int result = Integer.compare(x, other.x);
            if (result == 0) result = Integer.compare(y, other.y);
            if (result == 0) result = Integer.compare(z, other.z);
            return result;
        }

        boolean collinear(Point b, Point c) {
            long abX = b.x - x, abY = b.y - y, abZ = b.z - z;
            long acX = c.x - x, acY = c.y - y, acZ = c.z - z;
            return abY * acZ == abZ * acY && abZ * acX == abX * acZ && abX * acY == abY * acX;
        }
    }

    /** Rotate, never reverse: opposite faces and different type bytes remain distinguishable. */
    private record FaceKey(Point a, Point b, Point c, int type) {
        static FaceKey oriented(Point a, Point b, Point c, int type) {
            if (b.compareTo(a) < 0 && b.compareTo(c) < 0) return new FaceKey(b, c, a, type);
            if (c.compareTo(a) < 0) return new FaceKey(c, a, b, type);
            return new FaceKey(a, b, c, type);
        }
    }
}
