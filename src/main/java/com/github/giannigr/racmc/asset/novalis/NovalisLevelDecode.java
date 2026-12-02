package com.github.giannigr.racmc.asset.novalis;

import static com.github.giannigr.racmc.asset.novalis.NovalisLevelArt.*;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.*;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;

final class NovalisLevelDecode {
    private NovalisLevelDecode() {}

    static void require(boolean valid, String why) throws AssetFormatException {
        if (!valid) throw new AssetFormatException("Novalis Level 01: " + why + ".");
    }

    static void checkpoint(Rac1MediaLease lease) throws IOException {
        if (Thread.currentThread().isInterrupted() || !lease.isCurrent()) {
            throw new IOException("Novalis level media load cancelled or revoked");
        }
    }

    static ByteBuffer table(ByteBuffer gameplay, int field, int count, int stride) throws AssetFormatException {
        require(fits(gameplay, field, 4), "missing gameplay table pointer");
        int at = gameplay.getInt(field);
        require(at > 0 && fits(gameplay, at, 16L + (long) count * stride) && gameplay.getInt(at) == count,
                "missing or incompatible gameplay table at " + Integer.toHexString(field));
        return slice(gameplay, at + 16, count * stride);
    }

    static ByteBuffer coreBlock(NovalisRoomMedia media, int fromField, int toField) throws AssetFormatException {
        int from = media.index().getInt(fromField);
        int to = media.index().getInt(toField);
        require(from >= 0 && to > from && to <= media.coreBytes().length, "invalid core block extent");
        return slice(view(media.coreBytes()), from, to - from);
    }

    static Bounds bounds(List<Vertex> vertices) throws AssetFormatException {
        require(!vertices.isEmpty(), "mesh has no vertices");
        double x0 = Double.POSITIVE_INFINITY, y0 = x0, z0 = x0;
        double x1 = Double.NEGATIVE_INFINITY, y1 = x1, z1 = x1;
        for (Vertex v : vertices) {
            require(Double.isFinite(v.x()) && Double.isFinite(v.y()) && Double.isFinite(v.z()),
                    "non-finite mesh vertex");
            x0 = Math.min(x0, v.x());
            y0 = Math.min(y0, v.y());
            z0 = Math.min(z0, v.z());
            x1 = Math.max(x1, v.x());
            y1 = Math.max(y1, v.y());
            z1 = Math.max(z1, v.z());
        }
        return new Bounds(x0, y0, z0, x1, y1, z1);
    }

    static Bounds transformBounds(Bounds bounds, Transform t) {
        double x = (bounds.minX() + bounds.maxX()) * 0.5;
        double y = (bounds.minY() + bounds.maxY()) * 0.5;
        double z = (bounds.minZ() + bounds.maxZ()) * 0.5;
        double rx = x - bounds.minX(), ry = y - bounds.minY(), rz = z - bounds.minZ();
        double tx = t.worldX(x, y, z), ty = t.worldY(x, y, z), tz = t.worldZ(x, y, z);
        double dx = Math.abs(t.xx()) * rx + Math.abs(t.xy()) * ry + Math.abs(t.xz()) * rz;
        double dy = Math.abs(t.yx()) * rx + Math.abs(t.yy()) * ry + Math.abs(t.yz()) * rz;
        double dz = Math.abs(t.zx()) * rx + Math.abs(t.zy()) * ry + Math.abs(t.zz()) * rz;
        return new Bounds(tx - dx, ty - dy, tz - dz, tx + dx, ty + dy, tz + dz);
    }
}
