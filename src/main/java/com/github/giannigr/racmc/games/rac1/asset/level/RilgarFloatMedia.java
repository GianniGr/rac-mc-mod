package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.slice;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.u8;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.view;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Verified neutral collision for the sewer float. Preparation does not register a mover or carry. */
public final class RilgarFloatMedia {
    public static final int CARRIER_ROW = 1041;
    private static final Rac1ArtLevel LEVEL = Rac1ArtLevel.RILGAR_RACE_COURSE;
    private static final Hull CARRIER = new Hull(810, 48, 70,
            "57cc3c563f48fa81c445a011612baddbf7b0ecb33a8844f14d286f132c4ccff0");
    private static final Hull CHILD = new Hull(812, 8, 10,
            "a52c3031ce35208b8d164c4dab7b4304a818f310cb436eddb6a4a79437876d54");
    private static final String CARRIER_PARAMETERS = "1a9aabf006def6fd58384beebe8e0db0c1a1ee7719a028b90f43c7c9e01a1b50";
    private static final List<Placement> PLACEMENTS = List.of(
            new Placement(CARRIER_ROW, 57, 1078, 326.71228f, 137.7901f, 60.11816f),
            new Placement(1060, 19, 1097, 321.07663f, 135.698898f, 61.605705f),
            new Placement(1061, 20, 1098, 322.954712f, 136.395248f, 61.605705f),
            new Placement(1062, 52, 1099, 324.832794f, 137.091599f, 61.605705f),
            new Placement(1063, 53, 1100, 326.71228f, 137.7901f, 61.605705f),
            new Placement(1064, 54, 1101, 328.591003f, 138.48111f, 61.605705f),
            new Placement(1065, 55, 1102, 330.470093f, 139.175858f, 61.605705f),
            new Placement(1066, 56, 1103, 332.349182f, 139.870621f, 61.605705f));

    private record Hull(int classId, int vertices, int faces, String digest) {}
    private record Placement(int row, int uid, int parameter, float x, float y, float z) {}

    /** IDs remain stable across poses and do not depend on a composed movement mesh's indices. */
    public record Face(int placement, int sourceFace, Triangle neutral) {}

    public record Definition(TriangleMesh baked, long generation, Vec3 pivot, float sourceYaw, List<Face> faces) {
        public Definition {
            faces = List.copyOf(faces);
        }
    }

    private RilgarFloatMedia() {}

    public static Definition prepare(Rac1MediaLease lease, Rac1StaticCollision.Result baked)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        RilgarSewerMedia.requireEdition(lease.revision(), baked.geometrySha256());
        var source = Rac1LevelMedia.read(lease, LEVEL);
        var rows = Rac1MobyPlacement.table(source);
        var gameplay = source.gameplay();
        var carrier = hull(blob(source, CARRIER), CARRIER);
        var child = hull(blob(source, CHILD), CHILD);
        var result = new ArrayList<Face>(140);
        for (var placement : PLACEMENTS) {
            boolean root = placement.row == CARRIER_ROW;
            int at = placement.row * Rac1LevelMobys.STRIDE;
            var moby = Rac1MobyPlacement.decode(LEVEL, rows, placement.row);
            require(moby.classId() == (root ? CARRIER.classId : CHILD.classId)
                    && rows.getInt(at + 0xc) == placement.uid
                    && rows.getInt(at + 0x58) == placement.parameter
                    && rows.getFloat(at + 0x1c) == (root ? 1.9f : 1f)
                    && rows.getFloat(at + 0x30) == placement.x
                    && rows.getFloat(at + 0x34) == placement.y
                    && rows.getFloat(at + 0x38) == placement.z,
                    "Unverified Rilgar float placement " + placement.row);
            validateBinding(root, RilgarSewerMedia.parameters(gameplay, placement.parameter));
            var faces = root ? carrier : child;
            for (int id = 0; id < faces.size(); id++) {
                var face = faces.get(id);
                var pose = moby.sourcePose();
                result.add(new Face(placement.row, id, new Triangle(
                        placed(face.a(), pose), placed(face.b(), pose), placed(face.c(), pose))));
            }
        }
        int at = CARRIER_ROW * Rac1LevelMobys.STRIDE;
        var pivot = RilgarCourseTransform.sourceToWorld(rows.getFloat(at + 0x30),
                rows.getFloat(at + 0x34), rows.getFloat(at + 0x38));
        float yaw = rows.getFloat(at + 0x44);
        require(Float.isFinite(yaw), "Invalid Rilgar float heading");
        lease.checkValid();
        return new Definition(baked.mesh(), lease.generation(), pivot, yaw, result);
    }

    static void validateBinding(boolean carrier, ByteBuffer values) throws AssetFormatException {
        if (carrier) {
            require(values.remaining() == 192 && CARRIER_PARAMETERS.equals(digest(values)),
                    "Unverified Rilgar float initial parameters");
        } else {
            require(values.remaining() >= 0x84 && values.getInt(0x80) == CARRIER_ROW,
                    "Rilgar float child does not reference its carrier");
        }
    }

    private static ByteBuffer blob(Rac1LevelMedia source, Hull hull)
            throws AssetFormatException, DiscFormatException {
        var entry = source.coreIndex().mobyClass(hull.classId);
        require(entry != null, "Missing Rilgar float class " + hull.classId);
        return view(source.assets().classBlob(entry.offset()));
    }

    private static List<Triangle> hull(ByteBuffer blob, Hull kind) throws AssetFormatException {
        require(Rac1LevelBytes.fits(blob, 0, 0x28), "Missing Rilgar float collision header");
        int vertexBytes = kind.vertices * 8;
        var data = slice(blob, blob.getInt(0x10), 16 + vertexBytes + kind.faces * 4);
        float scale = blob.getFloat(0x24);
        require(data.getInt(0) == 0 && data.getInt(4) == 0 && data.getInt(8) == kind.faces * 4
                && data.getInt(12) == vertexBytes && digest(data).equals(kind.digest)
                && Float.isFinite(scale) && scale > 0, "Unverified Rilgar float class " + kind.classId + " hull");
        var points = new ArrayList<Vec3>(kind.vertices);
        for (int i = 0; i < kind.vertices; i++) {
            int at = 16 + i * 8;
            points.add(new Vec3(data.getShort(at), data.getShort(at + 2), data.getShort(at + 4))
                    .scale(scale / 1024.0));
        }
        var faces = new ArrayList<Triangle>(kind.faces);
        for (int id = 0; id < kind.faces; id++) {
            int at = 16 + vertexBytes + id * 4;
            int a = u8(data, at), b = u8(data, at + 1), c = u8(data, at + 2);
            require(a < points.size() && b < points.size() && c < points.size(), "Invalid Rilgar float face");
            faces.add(new Triangle(points.get(a), points.get(b), points.get(c)));
        }
        return faces;
    }

    private static Vec3 placed(Vec3 point, Rac1LevelArt.Transform pose) {
        return RilgarCourseTransform.sourceToWorld(pose.worldX(point.x, point.y, point.z),
                pose.worldY(point.x, point.y, point.z), pose.worldZ(point.x, point.y, point.z));
    }

    private static String digest(ByteBuffer bytes) {
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            sha.update(bytes.duplicate());
            return HexFormat.of().formatHex(sha.digest());
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }
}
