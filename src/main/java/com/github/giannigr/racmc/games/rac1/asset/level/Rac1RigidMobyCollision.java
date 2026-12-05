package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.*;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** The indexed, non-jointed mesh portion of a rigid MOBY collision block. */
final class Rac1RigidMobyCollision {
    record Face(Triangle triangle, int surfaceType) {}

    private Rac1RigidMobyCollision() {}

    /** Requires a complete triangle-only hull with one exact source surface type. */
    static List<Face> decodeComplete(ByteBuffer moby, int vertexCount, int faceCount, int surfaceType)
            throws AssetFormatException {
        var faces = decode(moby, vertexCount, faceCount);
        require(moby.getInt(moby.getInt(0x10)) == 0, "Unexpected rigid MOBY joint counts");
        require(faces.stream().allMatch(face -> face.surfaceType() == surfaceType),
                "Unexpected rigid MOBY hull surface type");
        return faces;
    }

    static List<Face> decode(ByteBuffer moby, int vertexCount, int faceCount) throws AssetFormatException {
        require(fits(moby, 0, 0x28), "Missing rigid MOBY header");
        int start = moby.getInt(0x10);
        require(start >= 0x28 && fits(moby, start, 16L + vertexCount * 8L + faceCount * 4L)
                && vertexCount > 0 && vertexCount <= 256 && faceCount > 0 && faceCount <= 1024,
                "Invalid rigid MOBY collision range");
        require(moby.getInt(start + 4) == 0 && moby.getInt(start + 8) == faceCount * 4
                && moby.getInt(start + 12) == vertexCount * 8, "Unexpected rigid MOBY collision layout");
        double scale = moby.getFloat(0x24);
        require(Double.isFinite(scale) && scale > 0 && scale <= 16, "Invalid rigid MOBY collision scale");
        // The native collision kernel works relative to a position scaled by 1024.
        scale /= 1024;
        var vertices = new ArrayList<Vec3>(vertexCount);
        int vertex = start + 16;
        for (int i = 0; i < vertexCount; i++, vertex += 8) {
            vertices.add(new Vec3(moby.getShort(vertex) * scale, moby.getShort(vertex + 2) * scale,
                    moby.getShort(vertex + 4) * scale));
        }
        var faces = new ArrayList<Face>(faceCount);
        for (int i = 0, face = vertex; i < faceCount; i++, face += 4) {
            int a = u8(moby, face), b = u8(moby, face + 1), c = u8(moby, face + 2);
            require(a < vertexCount && b < vertexCount && c < vertexCount && a != b && b != c && c != a,
                    "Invalid rigid MOBY face indices");
            // RaC1's winding is (v2-v0) × (v1-v0).
            var triangle = new Triangle(vertices.get(a), vertices.get(c), vertices.get(b));
            require(triangle.b().subtract(triangle.a()).cross(triangle.c().subtract(triangle.a())).lengthSqr() > 0,
                    "Degenerate rigid MOBY face");
            faces.add(new Face(triangle, u8(moby, face + 3)));
        }
        return List.copyOf(faces);
    }
}
