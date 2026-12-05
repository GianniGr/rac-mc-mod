package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.fits;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.slice;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.u8;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.view;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Transform;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.YawClearance;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;

/** Rigid collision and draw poses for the two verified L05 pairs, read on the Original admission lease. */
public final class RilgarButtonGeometry {
    private static final String NTSC_BAKED = "a0226a173625fe984499a950411b09a7680ad9985c8d01e0d82049ef3ca2aca9";
    private static final String PLATE_HULL = "3d78f89f62b36d8631199ef140d2b1284e7dc3b52c9acaaf9a76e1d2a9c07221";
    private static final String LEAF_HULL = "7ddcdf1239338ce6af185dda6b4e933ac445192fe50835abe121c3b758dc1704";

    public record Prepared(TriangleMesh baked, List<Pair> pairs, long leaseGeneration) {
        public Prepared { pairs = List.copyOf(pairs); }
    }
    public record Pair(ObjectPose plate, ObjectPose mirrored, ObjectPose plain) {}
    public record Surface(Transform drawPose, TriangleMesh mesh, AABB bounds, YawClearance.Hull hull) {
        /** Model-local art vertices already include class scale; this is the same instance pose as the hull. */
        public Matrix4d worldDrawMatrix() {
            double scale = RilgarCourseTransform.BLOCKS_PER_SOURCE_UNIT;
            Vec3 origin = world(drawPose, Vec3.ZERO);
            Vec3 x = RilgarCourseTransform.sourceToWorldDirection(drawPose.xx(), drawPose.yx(), drawPose.zx()).scale(scale);
            Vec3 y = RilgarCourseTransform.sourceToWorldDirection(drawPose.xy(), drawPose.yy(), drawPose.zy()).scale(scale);
            Vec3 z = RilgarCourseTransform.sourceToWorldDirection(drawPose.xz(), drawPose.yz(), drawPose.zz()).scale(scale);
            return new Matrix4d(x.x, x.y, x.z, 0, y.x, y.y, y.z, 0, z.x, z.y, z.z, 0,
                    origin.x, origin.y, origin.z, 1);
        }
    }

    public static final class ObjectPose {
        private final int row;
        private final Vec3 pivot;
        private final double roll, pitch, yaw, scale;
        private final boolean mirrored;
        private final List<TriangleMesh.Triangle> hull;

        private ObjectPose(ByteBuffer rows, Rac1MobyPlacement placement, double drop, boolean mirror,
                           List<TriangleMesh.Triangle> hull) {
            row = placement.row();
            int at = row * Rac1LevelMobys.STRIDE;
            var pose = placement.sourcePose();
            pivot = new Vec3(pose.x(), pose.y(), pose.z() - drop);
            scale = rows.getFloat(at + 0x1c);
            roll = rows.getFloat(at + 0x3c);
            pitch = rows.getFloat(at + 0x40);
            yaw = rows.getFloat(at + 0x44);
            mirrored = mirror || (rows.getInt(at + 0x60) & 0x8000) != 0;
            this.hull = hull;
        }

        public int row() { return row; }

        /** The relative angle is radians, signed in the original placed-yaw basis. */
        public Surface at(double relativeAngle) {
            var pose = Rac1LevelMobys.affine(pivot.x, pivot.y, pivot.z, roll, pitch, yaw + relativeAngle, scale, scale);
            if (mirrored) {
                pose = new Transform(pose.xx(), -pose.xy(), pose.xz(), pose.x(), pose.yx(), -pose.yy(), pose.yz(),
                        pose.y(), pose.zx(), -pose.zy(), pose.zz(), pose.z());
            }
            var triangles = new ArrayList<TriangleMesh.Triangle>(hull.size());
            AABB bounds = null;
            for (var face : hull) {
                Vec3 a = world(pose, face.a());
                Vec3 b = world(pose, mirrored ? face.b() : face.c());
                Vec3 c = world(pose, mirrored ? face.c() : face.b());
                if (b.subtract(a).cross(c.subtract(a)).lengthSqr() > 1e-14) {
                    triangles.add(new TriangleMesh.Triangle(a, b, c));
                }
                var faceBounds = new AABB(a, b).minmax(new AABB(c, c));
                bounds = bounds == null ? faceBounds : bounds.minmax(faceBounds);
            }
            return new Surface(pose, new TriangleMesh(triangles), bounds, YawClearance.Hull.ofTriangles(triangles));
        }

        public Vec3 worldPivot() {
            return RilgarCourseTransform.sourceToWorld(pivot.x, pivot.y, pivot.z);
        }
    }

    private RilgarButtonGeometry() {}

    /** Unproven editions and profiles keep their current behavior. No mesh is enrolled by this read. */
    public static Optional<Prepared> prepare(Rac1MediaLease lease, Rac1StaticCollision.Result baked) throws Exception {
        if (lease.revision() != Rac1DiscRevision.NTSC_U_V1_00 || !NTSC_BAKED.equals(baked.geometrySha256())) {
            return Optional.empty();
        }
        var source = Rac1LevelMedia.read(lease, Rac1ArtLevel.RILGAR_RACE_COURSE);
        var rows = Rac1MobyPlacement.table(source);
        var links = RilgarFloorButtonMedia.decode(source.gameplay(), rows);
        var plates = hull(source, 830, .03125f, 17, 24, 127, 16680, PLATE_HULL);
        var leaves = hull(source, 895, Float.intBitsToFloat(0x3e2aaaac), 8, 12, 31, 24575, LEAF_HULL);
        var pairs = links.stream().map(pair -> new Pair(new ObjectPose(rows, pair.button(), .35, false, plates),
                new ObjectPose(rows, pair.mirroredLeaf(), 0, true, leaves),
                new ObjectPose(rows, pair.plainLeaf(), 0, false, leaves))).toList();
        lease.checkValid();
        return Optional.of(new Prepared(baked.mesh(), pairs, lease.generation()));
    }

    private static List<TriangleMesh.Triangle> hull(Rac1LevelMedia source, int classId, float scale, int vertices,
            int faces, int type, int maxZ, String digest) throws Exception {
        var entry = source.coreIndex().mobyClass(classId);
        require(entry != null && entry.offset() > 0, "missing rigid Rilgar button class");
        int size = source.coreIndex().blockSize(entry.offset());
        require(size >= 64 && size <= 512 * 1024, "invalid rigid Rilgar button class extent");
        var blob = slice(view(source.coreBytes()), entry.offset(), size);
        int header = blob.getInt(0x10);
        int length = 16 + vertices * 8 + faces * 4;
        require(blob.getFloat(0x24) == scale && header >= 64 && fits(blob, header, length)
                && blob.getInt(header) == 0 && blob.getInt(header + 4) == 0
                && blob.getInt(header + 8) == faces * 4 && blob.getInt(header + 12) == vertices * 8,
                "unverified rigid Rilgar button class header");
        var hash = MessageDigest.getInstance("SHA-256");
        hash.update(slice(blob, header, length));
        require(digest.equals(HexFormat.of().formatHex(hash.digest())), "unverified rigid Rilgar button hull");
        var points = new ArrayList<Vec3>(vertices);
        int highest = Integer.MIN_VALUE;
        for (int i = 0; i < vertices; i++) {
            int at = header + 16 + i * 8;
            int z = blob.getShort(at + 4);
            highest = Math.max(highest, z);
            points.add(new Vec3(blob.getShort(at), blob.getShort(at + 2), z).scale(scale / 1024.0));
        }
        require(highest == maxZ, "unexpected rigid Rilgar button height");
        var result = new ArrayList<TriangleMesh.Triangle>(faces);
        for (int i = 0; i < faces; i++) {
            int at = header + 16 + vertices * 8 + i * 4;
            int a = u8(blob, at), b = u8(blob, at + 1), c = u8(blob, at + 2);
            require(a < vertices && b < vertices && c < vertices && u8(blob, at + 3) == type,
                    "invalid rigid Rilgar button face");
            result.add(new TriangleMesh.Triangle(points.get(a), points.get(b), points.get(c)));
        }
        return List.copyOf(result);
    }

    private static Vec3 world(Transform pose, Vec3 point) {
        return RilgarCourseTransform.sourceToWorld(pose.worldX(point.x, point.y, point.z),
                pose.worldY(point.x, point.y, point.z), pose.worldZ(point.x, point.y, point.z));
    }
}
