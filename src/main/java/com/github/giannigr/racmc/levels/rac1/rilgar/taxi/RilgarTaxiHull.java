package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.gameplay.collision.TriangleSweep;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Pose;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Segment;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Rilgar L05 class 998's rigid collision records, not its art or the trip's confinement spline. */
public final class RilgarTaxiHull {
    private static final int LEVEL = 5;
    private static final int CLASS = 998;
    private static final int VERTICES = 30;
    private static final int FACES = 48;
    private static final int COLLISION = 0x2a0;
    private static final float CLASS_SCALE = 1.0F / 6;
    private static final int RECORD_BYTES = 16 + VERTICES * 8 + FACES * 4;
    private static final String SHA256 = "aaf16dc7b08c3b2b4541653b69eb296d1a8077eb197238fc8d4e74564a6cdcb1";
    static final double CONTACT_DEPTH = .001;

    private record Archive(int sectors, int indexBytes, int packedBytes, int expandedBytes, int classOffset) {}

    private final List<Triangle> local;
    private final double radius;

    private RilgarTaxiHull(List<Triangle> local) {
        this.local = List.copyOf(local);
        radius = local.stream().mapToDouble(face -> Math.sqrt(Math.max(face.a().lengthSqr(),
                Math.max(face.b().lengthSqr(), face.c().lengthSqr())))).max().orElseThrow();
    }

    /** In-memory preparation on a caller-owned verified lease, without graphics memory or art decoding. */
    public static RilgarTaxiHull load(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, IOException, WadFormatException {
        lease.checkValid();
        var archive = switch (lease.revision()) {
            case NTSC_U_V1_00 -> new Archive(9033, 42_192, 13_826_007, 24_005_248, 0xE93640);
            case PAL_V2_00 -> new Archive(9019, 41_936, 13_797_532, 23_971_712, 0xE8AA80);
            default -> throw new AssetFormatException("Unsupported Rilgar taxi collision edition");
        };
        long sector = Rac1DiscTables.read(lease).levelSector(LEVEL);
        require(sector > 0, "Missing Rilgar level");
        var header = Rac1LevelHeader.read(lease, sector);
        long extent = (long) archive.sectors() * Rac1DiscTables.SECTOR_SIZE;
        require(header.id() == LEVEL && header.dataSector() == sector + 5 && header.dataSectors() == archive.sectors()
                && header.dataSector() * Rac1DiscTables.SECTOR_SIZE <= lease.imageSizeBytes() - extent,
                "Unexpected Rilgar level container");
        var data = Rac1LevelData.read(lease, header);
        require(data.coreIndexSize() == archive.indexBytes() && data.coreDataSize() == archive.packedBytes()
                && data.coreIndexOffset() >= Rac1LevelData.HEADER_SIZE
                && (long) data.coreIndexOffset() + data.coreIndexSize() <= data.coreDataOffset()
                && (long) data.coreDataOffset() + data.coreDataSize() <= extent,
                "Unexpected Rilgar core ranges");
        byte[] index = lease.readBytes(data.base() + data.coreIndexOffset(), data.coreIndexSize());
        var table = ByteBuffer.wrap(index).order(ByteOrder.LITTLE_ENDIAN);
        require(table.getInt(0x8c) == archive.expandedBytes() && table.getInt(0x1220) == archive.classOffset()
                && table.getInt(0x1224) == CLASS, "Unexpected Rilgar taxi class record");
        var assets = Rac1LevelAssets.loadCore(lease, LEVEL, data, index);
        var entry = assets.coreIndex().mobyClass(CLASS);
        require(entry.offset() == archive.classOffset(), "Wrong Rilgar taxi class offset");
        var hull = decode(assets.classBlob(entry.offset()), SHA256);
        lease.checkValid();
        return hull;
    }

    // The expected digest is fixed in load; an injected digest here permits ISO-free parser tests.
    static RilgarTaxiHull decode(byte[] bytes, String expectedDigest) throws AssetFormatException {
        var data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        require(data.limit() >= COLLISION + RECORD_BYTES && data.getInt(0x10) == COLLISION
                && data.getFloat(0x24) == CLASS_SCALE, "Invalid class-998 collision pointer or scale");
        require(data.getInt(COLLISION) == 0 && data.getInt(COLLISION + 4) == 0
                && data.getInt(COLLISION + 8) == FACES * 4 && data.getInt(COLLISION + 12) == VERTICES * 8,
                "Class 998 requires exactly the verified rigid triangle layout");
        require(digest(bytes).equals(expectedDigest), "Unexpected class-998 collision digest");

        var vertices = new Vec3[VERTICES];
        double unit = CLASS_SCALE / 1024.0 * RilgarCourseTransform.BLOCKS_PER_SOURCE_UNIT;
        int at = COLLISION + 16;
        for (int i = 0; i < VERTICES; i++, at += 8) {
            // Source X is forward, Y is lateral, Z is height. At Minecraft yaw zero, +Z is forward.
            vertices[i] = new Vec3(data.getShort(at + 2), data.getShort(at + 4), data.getShort(at)).scale(unit);
        }
        var faces = new ArrayList<Triangle>(FACES);
        for (int i = 0; i < FACES; i++, at += 4) {
            int a = Byte.toUnsignedInt(data.get(at));
            int b = Byte.toUnsignedInt(data.get(at + 1));
            int c = Byte.toUnsignedInt(data.get(at + 2));
            require(a < VERTICES && b < VERTICES && c < VERTICES && data.get(at + 3) == 31,
                    "Invalid class-998 triangle " + i);
            var first = vertices[a];
            var second = vertices[b];
            var third = vertices[c];
            require(second.subtract(first).cross(third.subtract(first)).lengthSqr() > 0,
                    "Degenerate class-998 triangle " + i);
            faces.add(new Triangle(first, second, third));
        }
        return new RilgarTaxiHull(faces);
    }

    Posed pose(Pose pose) {
        var faces = new ArrayList<Triangle>(local.size());
        AABB bounds = null;
        double radians = Math.toRadians(pose.yaw());
        for (var face : local) {
            var posed = rotate(face, pose.pivot(), radians);
            faces.add(posed);
            var faceBounds = new AABB(posed.a(), posed.b()).minmax(new AABB(posed.c(), posed.c()));
            bounds = bounds == null ? faceBounds : bounds.minmax(faceBounds);
        }
        return new Posed(bounds, new TriangleMesh(faces));
    }

    AABB sweepBounds(Segment interval) {
        return new AABB(interval.from().pivot(), interval.to().pivot()).inflate(radius + 1e-7);
    }

    /** Enclose the continuous yaw arc for native boxes and entity occupancy queries. */
    AABB sweptEnvelope(Segment interval) {
        double halfTurn = Math.toRadians(interval.signedTurn()) * .5;
        double margin = radius * (1 - Math.cos(halfTurn));
        return pose(interval.from()).bounds().minmax(pose(interval.to()).bounds()).inflate(margin + 1e-7, 0, margin + 1e-7);
    }

    /** Test an actor against the moving hull after the wide swept-envelope query. */
    boolean hitsActor(Segment interval, AABB body) {
        var from = interval.from();
        var to = interval.to();
        double turn = signedTurn(interval);
        double mid = from.yaw() + turn * .5;
        var middleYaw = (float) mid;
        var startOrientation = pose(new Pose(from.pivot(), middleYaw));
        // Every yaw sample stays within this distance of the midpoint orientation.
        // Sweep with the exact pivot translation, using that bound to cover the continuous turn.
        double halfArc = Math.toRadians(Math.abs(turn) * .5 + Math.abs(mid - middleYaw));
        double margin = 2 * radius * Math.sin(halfArc * .5);
        var relativeStep = from.pivot().subtract(to.pivot());
        var contact = startOrientation.solid().sweep(body.inflate(margin, 0, margin), relativeStep);
        if (contact.embedded() || contact.contact().filter(hit -> hit.fraction() < 1).isPresent()) return true;

        // The surface query cannot see a body that started wholly inside a closed shell.
        if (turn != 0) startOrientation = pose(from);
        if (!startOrientation.bounds().minmax(body).equals(startOrientation.bounds())) return false;
        var center = body.getCenter();
        double height = startOrientation.bounds().getYsize() + 1;
        return startOrientation.solid().clip(center, center.add(0, height, 0)).isPresent()
                && startOrientation.solid().clip(center, center.add(0, -height, 0)).isPresent();
    }

    record Sweep(int cabFace, TriangleSweep.Result baked) {}

    /** The shared segment's linear pivot and signed yaw, not a reconstruction of stock bob or bank. */
    Sweep sweep(TriangleSweep baked, Segment interval) {
        var from = interval.from();
        var to = interval.to();
        double turn = Math.toRadians(signedTurn(interval));
        double start = Math.toRadians(from.yaw());
        double speed = to.pivot().distanceTo(from.pivot()) + radius * Math.abs(turn);
        Sweep unresolved = null;
        for (int id = 0; id < local.size(); id++) {
            var face = local.get(id);
            var result = baked.face(t -> rotate(face, from.pivot().lerp(to.pivot(), t), start + turn * t), speed);
            if (result.status() == TriangleSweep.Status.CONTACT) return new Sweep(id, result);
            if (result.status() == TriangleSweep.Status.UNRESOLVED && unresolved == null) {
                unresolved = new Sweep(id, result);
            }
        }
        return unresolved;
    }

    private static double signedTurn(Segment interval) {
        return interval.signedTurn() + Mth.wrapDegrees(
                (double) interval.to().yaw() - interval.from().yaw() - interval.signedTurn());
    }

    private static Triangle rotate(Triangle face, Vec3 pivot, double angle) {
        double cos = Math.cos(angle), sin = Math.sin(angle);
        return new Triangle(rotate(face.a(), pivot, cos, sin), rotate(face.b(), pivot, cos, sin),
                rotate(face.c(), pivot, cos, sin));
    }

    private static Vec3 rotate(Vec3 point, Vec3 pivot, double cos, double sin) {
        return pivot.add(point.x * cos - point.z * sin, point.y, point.x * sin + point.z * cos);
    }

    record Posed(AABB bounds, TriangleMesh solid) {
        boolean supports(AABB body) {
            return !solid.overlaps(body) && TriangleMovement.supported(solid, body, CONTACT_DEPTH);
        }
    }

    private static String digest(byte[] bytes) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(bytes, COLLISION, RECORD_BYTES);
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static void require(boolean valid, String reason) throws AssetFormatException {
        if (!valid) throw new AssetFormatException(reason);
    }
}
