package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.fits;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.slice;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.u8;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Verified L01 cave-wall triangle receiver data. Reading it does not enroll or break the wall. */
public final class NovalisCaveWallMedia {
    public static final int PLACEMENT = 857;
    public static final int MOBY_CLASS = 729;

    private static final int COLLISION_OFFSET_FIELD = 0x10;
    private static final int HEADER_BYTES = 16;
    private static final int PRIMITIVE_BYTES = 5 * 32;
    private static final int VERTEX_BYTES = 224 * 8;
    private static final int FACE_BYTES = 332 * 4;
    private static final int VERTICES_AT = HEADER_BYTES + PRIMITIVE_BYTES;
    private static final int FACES_AT = VERTICES_AT + VERTEX_BYTES;
    private static final int PAYLOAD_BYTES = FACES_AT + FACE_BYTES;

    private NovalisCaveWallMedia() {}

    public static List<TriangleMesh.Triangle> read(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        var source = Rac1LevelMedia.read(lease, Rac1ArtLevel.NOVALIS);
        var row = Rac1MobyPlacement.decode(Rac1ArtLevel.NOVALIS, Rac1MobyPlacement.table(source), PLACEMENT);
        require(row.classId() == MOBY_CLASS && row.visitFlags() == 0, "Unexpected Novalis cave wall placement");
        var scenery = new Rac1LevelScenery(source, new Rac1LevelTextures(source), new Rac1LevelLights(source));
        var blob = scenery.blob(source.coreIndex().mobyClass(MOBY_CLASS));
        int start = blob.getInt(COLLISION_OFFSET_FIELD);
        require(start >= COLLISION_OFFSET_FIELD + Integer.BYTES && fits(blob, start, PAYLOAD_BYTES),
                "Missing Novalis cave wall collision section");
        var triangles = decodeTriangles(slice(blob, start, PAYLOAD_BYTES),
                Rac1LevelMobys.reader(blob).scale(), row.sourcePose());
        lease.checkValid();
        return triangles;
    }

    // The verified class contains primitives followed by vertices then faces. Only the indexed
    // triangle section is used here; this is not a general MOBY primitive or animation decoder.
    static List<TriangleMesh.Triangle> decodeTriangles(ByteBuffer collision, double classScale,
            Rac1LevelArt.Transform pose) throws AssetFormatException {
        require(fits(collision, 0, PAYLOAD_BYTES) && collision.getInt(4) == PRIMITIVE_BYTES
                && collision.getInt(8) == FACE_BYTES && collision.getInt(12) == VERTEX_BYTES,
                "Unexpected Novalis cave wall collision extent");
        require(Double.isFinite(classScale) && classScale > 0, "Invalid Novalis cave wall class scale");
        var vertices = new Vec3[VERTEX_BYTES / 8];
        double unit = classScale / 1024;
        for (int i = 0; i < vertices.length; i++) {
            int at = VERTICES_AT + i * 8;
            double x = collision.getShort(at) * unit;
            double y = collision.getShort(at + 2) * unit;
            double z = collision.getShort(at + 4) * unit;
            vertices[i] = NovalisLevel.sourceToWorld(pose.worldX(x, y, z), pose.worldY(x, y, z),
                    pose.worldZ(x, y, z));
            require(Rac1CollisionProfile.Transform.bounded(vertices[i]), "Invalid Novalis cave wall vertex");
        }
        var triangles = new ArrayList<TriangleMesh.Triangle>(FACE_BYTES / 4);
        for (int at = FACES_AT; at < PAYLOAD_BYTES; at += 4) {
            int first = u8(collision, at);
            int second = u8(collision, at + 1);
            int third = u8(collision, at + 2);
            require(first < vertices.length && second < vertices.length && third < vertices.length,
                    "Novalis cave wall vertex index out of bounds");
            Vec3 a = vertices[first];
            // Retail winding uses (v2 - v0) cross (v1 - v0).
            Vec3 b = vertices[third];
            Vec3 c = vertices[second];
            if (b.subtract(a).cross(c.subtract(a)).lengthSqr() > 1e-14) {
                triangles.add(new TriangleMesh.Triangle(a, b, c));
            }
        }
        require(!triangles.isEmpty(), "Empty Novalis cave wall triangle section");
        return List.copyOf(triangles);
    }
}
