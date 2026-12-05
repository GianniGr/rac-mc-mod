package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.fits;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.slice;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.view;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import com.mojang.logging.LogUtils;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Verified original platform and wall-panel placements for the Kerwan course. */
public final class KerwanTowerMedia {
    public static final int CLASS = 928;
    public static final List<Integer> ROWS = List.of(957, 958);
    public static final boolean ENABLED = Boolean.parseBoolean(System.getProperty("racmc.kerwanMoverPreview", "true"));
    private static final List<Placement> PLACEMENTS = List.of(
            new Placement(6, 69, 868, 61),
            new Placement(7, 70, 868, 62),
            new Placement(8, 71, 868, 63),
            new Placement(9, 72, 868, 64),
            new Placement(10, 73, 868, 65),
            new Placement(11, 78, 868, 66),
            new Placement(12, 79, 868, 67),
            new Placement(13, 81, 868, 68, 40, 0),
            new Placement(939, 74, 905, 985),
            new Placement(940, 76, 905, 986),
            new Placement(957, 80, CLASS, 1003, 39, 2.043686),
            new Placement(958, 82, CLASS, 1004, 41, 2.043468));

    private record Placement(int row, int uid, int type, int pvar, int spline, double stroke) {
        Placement(int row, int uid, int type, int pvar) {
            this(row, uid, type, pvar, -1, 0);
        }
    }

    private record Binding(Vec3 first, Vec3 last, Rac1LevelArt.Transform art, int dwell, int initialDelay) {}

    /** The preview starts at the first exposed end and uses continuous eased travel in both directions. */
    public record Route(int row, Vec3 first, Vec3 last, List<TriangleMesh.Triangle> faces, TriangleMesh hull,
                        List<Integer> surfaceTypes, AABB bounds, int dwellTicks, int startDelayTicks) {
        private static final int TRAVEL_TICKS = 80;

        public int period() {
            return 2 * (TRAVEL_TICKS + dwellTicks);
        }

        public Vec3 pivot(int tick) {
            if (tick < 0) return first;
            tick = Math.floorMod(tick, period());
            int leg = TRAVEL_TICKS + dwellTicks;
            boolean returning = tick >= leg;
            double progress = Math.min(1, (tick % leg) / (double) TRAVEL_TICKS);
            double eased = progress < .5 ? 2 * progress * progress : 1 - 2 * (1 - progress) * (1 - progress);
            return returning ? last.lerp(first, eased) : first.lerp(last, eased);
        }

        public TriangleMesh.Placed at(Vec3 pivot) {
            return new TriangleMesh.Placed(hull, pivot, bounds.move(pivot));
        }
    }

    private KerwanTowerMedia() {}

    public static List<Route> prepare(OriginalCollisionProfile profile, Rac1StaticCollision.Result collision,
                                      Rac1MediaLease lease) throws Exception {
        if (profile != KerwanLevel.ORIGINAL_COLLISION) return List.of();
        require(profile.digests().contains(collision.geometrySha256()), "Mismatched Kerwan Original terrain");
        var source = Rac1LevelMedia.read(lease, Rac1ArtLevel.KERWAN);
        var panels = hull(source, CLASS);
        require(panels.size() == 320, "Unexpected class-928 face count");
        var rows = Rac1MobyPlacement.table(source);
        var hulls = new HashMap<Integer, List<Rac1RigidMobyCollision.Face>>();
        hulls.put(CLASS, panels);
        var routes = new ArrayList<Route>(PLACEMENTS.size());
        for (var id : PLACEMENTS) {
            try {
                var binding = bind(id, rows, source.gameplay());
                var faces = hulls.get(id.type());
                if (faces == null) {
                    faces = hull(source, id.type());
                    hulls.put(id.type(), faces);
                }
                var local = faces.stream().map(Rac1RigidMobyCollision.Face::triangle)
                        .map(face -> new TriangleMesh.Triangle(vector(binding.art(), face.a()),
                                vector(binding.art(), face.b()), vector(binding.art(), face.c()))).toList();
                var bounds = local.stream().map(face -> new AABB(face.a(), face.b()).minmax(new AABB(face.c(), face.c())))
                        .reduce(AABB::minmax).orElseThrow();
                var path = bounds.move(binding.first()).minmax(bounds.move(binding.last()));
                require(path.getXsize() < 24 && path.getYsize() < 24 && path.getZsize() < 24, "Unbounded Kerwan mover");
                routes.add(new Route(id.row(), binding.first(), binding.last(), local, new TriangleMesh(local),
                        faces.stream().map(Rac1RigidMobyCollision.Face::surfaceType).toList(), bounds,
                        Math.ceilDiv(binding.dwell(), 3), Math.ceilDiv(binding.initialDelay(), 3)));
            } catch (AssetFormatException refused) {
                if (id.type() == CLASS) throw refused;
                LogUtils.getLogger().warn("Kerwan preview platform row {} could not be verified.", id.row(), refused);
            }
        }
        lease.checkValid();
        return List.copyOf(routes);
    }

    /** Match the exact hull, wall tags and motion that will be used by both level instances. */
    public static String digest(List<Route> routes) {
        if (routes.isEmpty()) return "";
        try {
            var hash = MessageDigest.getInstance("SHA-256");
            try (var data = new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(), hash))) {
                for (var route : routes) {
                    data.writeInt(route.row());
                    write(data, route.first());
                    write(data, route.last());
                    data.writeInt(route.dwellTicks());
                    data.writeInt(route.startDelayTicks());
                    data.writeInt(route.faces().size());
                    for (int i = 0; i < route.faces().size(); i++) {
                        var face = route.faces().get(i);
                        write(data, face.a());
                        write(data, face.b());
                        write(data, face.c());
                        data.writeInt(route.surfaceTypes().get(i));
                    }
                }
            }
            return HexFormat.of().formatHex(hash.digest());
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    private static void write(DataOutputStream data, Vec3 point) throws IOException {
        data.writeDouble(point.x);
        data.writeDouble(point.y);
        data.writeDouble(point.z);
    }

    private static List<Rac1RigidMobyCollision.Face> hull(Rac1LevelMedia source, int type) throws AssetFormatException {
        var entry = source.coreIndex().mobyClass(type);
        require(entry != null && entry.offset() > 0, "Missing Kerwan mover class");
        var blob = slice(view(source.coreBytes()), entry.offset(), source.coreIndex().blockSize(entry.offset()));
        int collider = record(blob, 0x10, 4).getInt(0);
        var header = record(blob, collider, 16);
        int vertices = header.getInt(12);
        int faces = header.getInt(8);
        require(header.getInt(0) == 0 && header.getInt(4) == 0 && faces > 0 && faces % 4 == 0
                && vertices > 0 && vertices % 8 == 0, "Unexpected Kerwan mover rigid hull");
        return Rac1RigidMobyCollision.decode(blob, vertices / 8, faces / 4);
    }

    public static boolean matchesArt(int row, int type) {
        return PLACEMENTS.stream().anyMatch(placement -> placement.row() == row && placement.type() == type);
    }

    public static boolean isMoverRow(int row) {
        return PLACEMENTS.stream().anyMatch(placement -> placement.row() == row);
    }

    public static boolean isWallPanel(int row) {
        return row == 939 || row == 940 || ROWS.contains(row);
    }

    /** The two class-868 ledges overlap at the authored stops; their scripts advance independently. */
    public static boolean sharesAuthoredHullSpace(int row, int other) {
        return (row == 11 && other == 12) || (row == 12 && other == 11);
    }

    static Rac1LevelArt.Transform artPose(int row, ByteBuffer rows, ByteBuffer gameplay) throws AssetFormatException {
        var id = PLACEMENTS.stream().filter(placement -> placement.row() == row).findFirst().orElseThrow();
        return bind(id, rows, gameplay).art();
    }

    private static Binding bind(Placement id, ByteBuffer rows, ByteBuffer game) throws AssetFormatException {
        int at = id.row() * Rac1LevelMobys.STRIDE;
        var row = record(rows, at, Rac1LevelMobys.STRIDE);
        require(Rac1MobyPlacement.classId(rows, id.row()) == id.type() && row.getInt(0x0c) == id.uid()
                && row.getInt(0x58) == id.pvar() && (row.getInt(0x60) & 0x8100) == 0,
                "Unexpected Kerwan mover placement");
        var placed = Rac1LevelMobys.transform(rows, at);
        int pvarIndex = record(game, 0x54, 4).getInt(0);
        int pvarData = record(game, 0x58, 4).getInt(0);
        int paths = record(game, 0x70, 4).getInt(0);
        require(pvarIndex > 0 && pvarData > 0 && paths > 0 && row.getInt(0x58) >= 0,
                "Missing Kerwan platform tables");
        var entry = record(game, pvarIndex + 8L * row.getInt(0x58), 8);
        require(entry.getInt(0) >= 0 && entry.getInt(4) >= 0x118, "Truncated Kerwan platform parameters");
        var pvar = record(game, (long) pvarData + entry.getInt(0), entry.getInt(4));
        double scale = pvar.getFloat(0xfc);
        int dwell = pvar.getInt(0xf0);
        int startTimer = pvar.getInt(0x100);
        int direction = pvar.getInt(0xf8);
        int splineId = pvar.getInt(0xe0);
        require((direction == 0 || direction == 1) && startTimer >= 0 && startTimer <= 3600
                && dwell >= 0 && dwell <= 6000 && scale > 0 && scale <= 16
                && (id.spline() < 0 || splineId == id.spline()),
                "Unexpected Kerwan platform parameters");
        if (id.type() == CLASS) {
            require(direction == 1 && startTimer <= 1 && dwell == 60,
                    "Unexpected Kerwan wall-panel parameters");
        }
        var path = record(game, paths, 16);
        require(splineId >= 0 && path.getInt(0) > splineId && path.getInt(4) > 0, "Missing Kerwan platform spline");
        int offset = record(game, paths + 16L + 4L * splineId, 4).getInt(0);
        require(offset >= 0, "Missing Kerwan platform spline offset");
        long start = (long) paths + path.getInt(4) + offset;
        int count = record(game, start, 16).getInt(0);
        require(count >= 2 && count <= 256, "Invalid Kerwan platform spline size");
        var spline = record(game, start, 16 + 16 * count);
        Vec3 first = point(spline, 16), last = point(spline, 16 * count);
        double stroke = first.distanceTo(last);
        require(stroke > .001 && stroke <= 12, "Invalid Kerwan platform stroke");
        if (id.type() == CLASS) {
            require(Math.abs(first.x - last.x) < .001 && Math.abs(first.y - last.y) < .001
                    && Math.abs(stroke - id.stroke()) < .00001, "Unexpected Kerwan wall-panel stroke");
        }
        var art = Rac1LevelMobys.affine(placed.x(), placed.y(), placed.z(), row.getFloat(0x3c), row.getFloat(0x40),
                row.getFloat(0x44), scale, scale);
        return direction == 1 ? new Binding(first, last, art, dwell, startTimer)
                : new Binding(last, first, art, dwell, startTimer);
    }

    private static ByteBuffer record(ByteBuffer data, long at, int size) throws AssetFormatException {
        require(fits(data, at, size), "Kerwan platform record outside verified media");
        return slice(data, (int) at, size);
    }

    private static Vec3 point(ByteBuffer data, int at) throws AssetFormatException {
        var source = new Vec3(data.getFloat(at), data.getFloat(at + 4), data.getFloat(at + 8));
        require(Rac1CollisionProfile.Transform.bounded(source), "Invalid Kerwan platform spline position");
        return KerwanLevel.sourceToWorld(source.x, source.y, source.z);
    }

    private static Vec3 vector(Rac1LevelArt.Transform transform, Vec3 vertex) {
        return KerwanLevel.sourceToWorldDirection(transform.worldX(vertex.x, vertex.y, vertex.z) - transform.x(),
                transform.worldY(vertex.x, vertex.y, vertex.z) - transform.y(),
                transform.worldZ(vertex.x, vertex.y, vertex.z) - transform.z()).scale(KerwanLevel.BLOCKS_PER_SOURCE_UNIT);
    }
}
