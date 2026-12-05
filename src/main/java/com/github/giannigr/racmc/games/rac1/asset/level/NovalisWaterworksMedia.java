package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.*;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksRoute;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStoneSupport;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStones;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import net.minecraft.world.phys.Vec3;

/** Reads only the enrolled Waterworks gameplay rows from verified level 01. */
public final class NovalisWaterworksMedia {
    // Both supported retail editions produced this exact connected top and placement/script digest.
    private static final String REVIEWED_STONE_SUPPORT =
            "562fada6e095692cdab4408e7c85849a2cfd73ae38b3f787f4f88d026f64eb8c";

    public record Ready(WaterworksRoute route, WaterworksStones.Script stones,
                        Map<Integer, WaterworksStoneSupport> nativeTops, String stoneTopDigest) {}
    public record StoneSupportCandidate(Ready ready, List<List<Triangle>> tops, List<WaterworksStoneSupport> support) {}

    private NovalisWaterworksMedia() {}

    public static Ready read(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        var source = Rac1LevelMedia.read(lease, Rac1ArtLevel.NOVALIS);
        var rows = rows(source);
        var ready = read(source.gameplay(), rows);
        var candidate = readStoneSupportCandidate(source, rows, ready);
        lease.checkValid();
        String stoneTopDigest = stoneSupportDigest(candidate);
        requireReviewedStoneSupport(stoneTopDigest);
        var nativeTops = new HashMap<Integer, WaterworksStoneSupport>();
        for (int i = 0; i < ready.stones().stones().size(); i++) {
            nativeTops.put(ready.stones().stones().get(i).placement(), candidate.support().get(i));
        }
        return new Ready(ready.route(), ready.stones(), Map.copyOf(nativeTops), stoneTopDigest);
    }

    static void requireReviewedStoneSupport(String digest) throws AssetFormatException {
        require(REVIEWED_STONE_SUPPORT.equals(digest), "Unreviewed Waterworks stone collision for this verified disc");
    }

    /** In-place verification entry point. This does not enroll the candidate in a level. */
    public static StoneSupportCandidate readStoneSupportCandidate(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        var source = Rac1LevelMedia.read(lease, Rac1ArtLevel.NOVALIS);
        var rows = rows(source);
        var candidate = readStoneSupportCandidate(source, rows, read(source.gameplay(), rows));
        lease.checkValid();
        return candidate;
    }

    private static StoneSupportCandidate readStoneSupportCandidate(Rac1LevelMedia source, ByteBuffer rows, Ready ready)
            throws AssetFormatException {
        var entry = source.coreIndex().mobyClass(701);
        require(entry != null && entry.offset() > 0, "Missing Waterworks class 701");
        var core = view(source.coreBytes());
        var packed = slice(core, entry.offset(), source.coreIndex().blockSize(entry.offset()));
        var faces = Rac1RigidMobyCollision.decode(packed, 81, 144);
        var tops = new ArrayList<List<Triangle>>(3);
        var uids = List.of(76, 77, 82);
        for (var stone : ready.stones().stones()) {
            int row = stone.placement() * Rac1LevelMobys.STRIDE;
            require(rows.getInt(row) == Rac1LevelMobys.STRIDE && rows.getInt(row + 0x0c) == uids.get(tops.size())
                    && (rows.getInt(row + 0x60) & 0x8000) == 0
                    && rows.getFloat(row + 0x3c) == 0 && rows.getFloat(row + 0x40) == 0,
                    "Unexpected Waterworks cap orientation " + stone.placement());
            tops.add(supportTop(faces, Rac1LevelMobys.transform(rows, row)));
        }
        return new StoneSupportCandidate(ready, List.copyOf(tops), tops.stream().map(WaterworksStoneSupport::new).toList());
    }

    public static String stoneSupportDigest(StoneSupportCandidate candidate) {
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
        var scratch = ByteBuffer.allocate(3 * Double.BYTES);
        digestPoint(digest, scratch, candidate.ready().stones().trigger());
        for (int i = 0; i < candidate.tops().size(); i++) {
            var stone = candidate.ready().stones().stones().get(i);
            var faces = candidate.tops().get(i);
            scratch.clear().putInt(stone.placement()).putInt(stone.delayAt60Hz()).putInt(faces.size()).flip();
            digest.update(scratch);
            digestPoint(digest, scratch, stone.home());
            for (var face : faces) {
                digestPoint(digest, scratch, face.a());
                digestPoint(digest, scratch, face.b());
                digestPoint(digest, scratch, face.c());
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void digestPoint(MessageDigest digest, ByteBuffer scratch, Vec3 point) {
        scratch.clear().putDouble(point.x).putDouble(point.y).putDouble(point.z).flip();
        digest.update(scratch);
    }

    private static ByteBuffer rows(Rac1LevelMedia source) throws AssetFormatException {
        return Rac1LevelDecode.table(source.gameplay(), 0x44, source.profile().mobys(), Rac1LevelMobys.STRIDE);
    }

    private static Ready read(ByteBuffer gameplay, ByteBuffer rows) throws AssetFormatException {
        var flow = pvar(gameplay, rows, 691, 679, 0x74);
        require(flow.getInt(0x70) == 2 && flow.getInt(0) == 43 && flow.getInt(4) == 44
                && flow.getFloat(0x64) == 12, "Unexpected Waterworks flow binding");
        var route = new WaterworksRoute(List.of(path(gameplay, 43, 236), path(gameplay, 44, 21)));
        return new Ready(route, stones(gameplay, rows), Map.of(), "");
    }

    static List<Triangle> supportTop(List<Rac1RigidMobyCollision.Face> faces, Rac1LevelArt.Transform pose)
            throws AssetFormatException {
        var flat = new ArrayList<Triangle>();
        for (var face : faces) {
            if ((face.surfaceType() & 31) == 0) continue; // Retail's solid hero query excludes water.
            var local = face.triangle();
            var a = relativeBlockPoint(pose, local.a());
            var b = relativeBlockPoint(pose, local.b());
            var c = relativeBlockPoint(pose, local.c());
            // The retained cap rays hit within .005 of the pivot; keep the adjacent near-flat patch,
            // excluding the underside and side shell even where they extend farther in plan view.
            if (Math.abs(a.y) > .02 || Math.abs(b.y) > .02 || Math.abs(c.y) > .02
                    || b.subtract(a).cross(c.subtract(a)).normalize().y < Math.sqrt(.5)) continue;
            require(a.horizontalDistanceSqr() <= 9 && b.horizontalDistanceSqr() <= 9 && c.horizontalDistanceSqr() <= 9,
                    "Waterworks cap outside the enrolled placement envelope");
            flat.add(new Triangle(a, b, c));
        }
        var mesh = new TriangleMesh(flat);
        var center = mesh.clip(new Vec3(0, .03, 0), new Vec3(0, -.03, 0));
        require(center.isPresent(), "Missing Waterworks top at the tracked pivot");
        var selected = new ArrayList<Triangle>();
        selected.add(flat.remove(center.orElseThrow().triangleId()));
        // Join only whole shared edges. A detached coplanar decoration or corner touch is not a foothold.
        for (int i = 0; i < selected.size(); i++) {
            var face = selected.get(i);
            for (var it = flat.iterator(); it.hasNext();) {
                var other = it.next();
                if (sharedVertices(face, other) >= 2) {
                    selected.add(other);
                    it.remove();
                }
            }
        }
        return List.copyOf(selected);
    }

    private static int sharedVertices(Triangle a, Triangle b) {
        int shared = 0;
        for (Vec3 point : List.of(a.a(), a.b(), a.c())) {
            if (point.equals(b.a()) || point.equals(b.b()) || point.equals(b.c())) shared++;
        }
        return shared;
    }

    private static Vec3 relativeBlockPoint(Rac1LevelArt.Transform pose, Vec3 point) {
        return NovalisLevel.sourceToWorldDirection(
                pose.worldX(point.x, point.y, point.z) - pose.x(),
                pose.worldY(point.x, point.y, point.z) - pose.y(),
                pose.worldZ(point.x, point.y, point.z) - pose.z()).scale(NovalisLevel.BLOCKS_PER_SOURCE_UNIT);
    }

    private static WaterworksStones.Script stones(ByteBuffer gameplay, ByteBuffer rows) throws AssetFormatException {
        int cuboids = gameplay.getInt(0x60);
        int triggerRecord = 18;
        require(cuboids > 0 && fits(gameplay, cuboids, 16 + (triggerRecord + 1) * 0x80)
                && gameplay.getInt(cuboids) > triggerRecord, "Missing Waterworks entrance trigger");
        Vec3 trigger = worldPoint(gameplay, cuboids + 16 + triggerRecord * 0x80 + 0x30);
        require(trigger.distanceToSqr(new Vec3(16.46, 67.25, 5.73)) < .01, "Unexpected Waterworks trigger position");
        var placements = new ArrayList<WaterworksStones.Stone>(3);
        var delays = List.of(45, 60, 73);
        for (int id : WaterworksStones.ROWS) {
            var data = pvar(gameplay, rows, id, 701, 0x8a);
            int delay = u16(data, 0x88);
            require(data.getInt(0x80) == triggerRecord && delay == delays.get(placements.size()),
                    "Unexpected Waterworks fall script " + id);
            var transform = Rac1LevelMobys.transform(rows, id * Rac1LevelMobys.STRIDE);
            var home = NovalisLevel.sourceToWorld(transform.x(), transform.y(), transform.z());
            require(home.x > 25 && home.x < 32 && home.y > 83 && home.y < 86 && home.z > 7 && home.z < 13,
                    "Unexpected Waterworks stone pose " + id);
            placements.add(new WaterworksStones.Stone(id, home, delay));
        }
        return new WaterworksStones.Script(trigger, placements);
    }

    private static ByteBuffer pvar(ByteBuffer gameplay, ByteBuffer rows, int row, int type, int minimum)
            throws AssetFormatException {
        int at = row * Rac1LevelMobys.STRIDE;
        require(fits(rows, at, Rac1LevelMobys.STRIDE) && rows.getInt(at + 0x18) == type,
                "Missing enrolled Waterworks object " + row);
        int index = rows.getInt(at + 0x58);
        int table = gameplay.getInt(0x54);
        int base = gameplay.getInt(0x58);
        require(table > 0 && base > table && index >= 0 && index < (base - table) / 8
                && fits(gameplay, table + index * 8, 8), "Invalid Waterworks PVAR index");
        int entry = table + index * 8;
        int offset = gameplay.getInt(entry);
        int size = gameplay.getInt(entry + 4);
        require(offset >= 0 && size >= minimum && (long) base + offset + size <= gameplay.limit(),
                "Invalid Waterworks PVAR range");
        return slice(gameplay, base + offset, size);
    }

    private static List<Vec3> path(ByteBuffer gameplay, int id, int expectedCount) throws AssetFormatException {
        int section = gameplay.getInt(0x70);
        require(section > 0 && fits(gameplay, section, 16 + (id + 1) * 4), "Missing Waterworks path table");
        int relative = gameplay.getInt(section + 4);
        int size = gameplay.getInt(section + 8);
        require(gameplay.getInt(section) > id && relative >= 16 + (id + 1) * 4
                && (long) section + relative <= gameplay.limit()
                && fits(gameplay, section + relative, size), "Invalid Waterworks path table");
        var data = slice(gameplay, section + relative, size);
        int offset = gameplay.getInt(section + 16 + id * 4);
        require(fits(data, offset, 16 + expectedCount * 16) && data.getInt(offset) == expectedCount,
                "Invalid Waterworks path " + id);
        var points = new ArrayList<Vec3>(expectedCount);
        for (int i = 0; i < expectedCount; i++) {
            int at = offset + 16 + i * 16;
            Vec3 point = worldPoint(data, at);
            require(point.x > 0 && point.x < 128 && point.y > 60 && point.y < 95 && point.z > -60 && point.z < 24,
                    "Waterworks spline point outside the chute");
            require(i == 0 || point.distanceToSqr(points.getLast()) > 1e-8, "Repeated Waterworks spline point");
            points.add(point);
        }
        return List.copyOf(points);
    }

    private static Vec3 worldPoint(ByteBuffer data, int offset) {
        return NovalisLevel.sourceToWorld(data.getFloat(offset), data.getFloat(offset + 4), data.getFloat(offset + 8));
    }
}
