package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.slice;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.view;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarTaxiDiscovery.Departure;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Source geometry only. No timing, tilt, carry or route admission is inferred from path records. */
public final class RilgarTaxiRailSource {
    private static final int COUNT = 200;
    private static final String PVAR = "d7d6ef00f39a1368a8fca2affc25ebf3ddcc891ea9ac48a3362a323fbf146155";
    private static final Spec TWO = new Spec(2, 1345, 469, 1378, 32, 68, 0xa4,
            "e9848d91acd1aea81415f8746c6aea3db27addb5082c7c68b99cec90ee7cd0c1",
            "66d368290a7606b8a75666d58e621236fb0d20c31768119a564bba9bf9317449");
    private static final Spec FOUR = new Spec(4, 1346, 507, 1379, 30, 67, 0xa8,
            "774dc79ee74e530dec89c58306f9e61e073e3cff16523741db79f4f5695a6c0e",
            "6bc572a1ebc0d0ccc1821d239dda6913d8b2d62615cce8e320a80719826061c3");

    private record Spec(int stop, int row, int uid, int parameter, int cuboid, int spline, int slot,
                        String cuboidDigest, String splineDigest) {}
    public record Dock(int stop, int placement, int uid, int cuboid, Vec3 centre, float yaw) {}
    public record Point(Vec3 source, int auxiliaryWord) {}
    public record Rail(int spline, int from, int to, List<Point> points) {
        public Rail { points = List.copyOf(points); }
    }

    private final Dock waterfront;
    private final Dock plaza;
    private final Rail outbound;
    private final Rail inbound;

    private RilgarTaxiRailSource(Dock waterfront, Dock plaza, Rail outbound, Rail inbound) {
        this.waterfront = waterfront;
        this.plaza = plaza;
        this.outbound = outbound;
        this.inbound = inbound;
    }

    /** One verified gameplay section; does not load graphics, the core or unrelated levels. */
    public static RilgarTaxiRailSource load(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        lease.checkValid();
        var level = Rac1ArtLevel.RILGAR_RACE_COURSE;
        var archive = Rac1LevelProfile.of(level).archive(lease.revision());
        long sector = Rac1DiscTables.read(lease).levelSector(level.number());
        require(sector > 0, "Rilgar header is missing");
        byte[] raw = lease.readSectors(sector, 5);
        var header = Rac1LevelHeader.of(raw);
        require(header.id() == level.number() && header.dataSector() == sector + 5
                && header.dataSectors() == archive.containerSectors(), "Unexpected Rilgar gameplay container");
        var range = view(raw);
        long ntsc = header.dataSector() + archive.containerSectors();
        long pal = ntsc + archive.gameplaySectors();
        Rac1LevelMedia.checkRange(lease.imageSizeBytes(), range, 0x10, ntsc, archive.gameplaySectors());
        Rac1LevelMedia.checkRange(lease.imageSizeBytes(), range, 0x18, pal, archive.gameplaySectors());
        long selected = lease.revision() == Rac1DiscRevision.NTSC_U_V1_00 ? ntsc : pal;
        var source = decode(view(WadDecoder.decode(lease.readSectors(selected, archive.gameplaySectors()),
                archive.gameplayBytes())));
        lease.checkValid();
        return source;
    }

    static RilgarTaxiRailSource decode(ByteBuffer gameplay) throws AssetFormatException {
        require(gameplay.limit() >= 0x74, "Short Rilgar gameplay header");
        return new RilgarTaxiRailSource(dock(gameplay, TWO), dock(gameplay, FOUR),
                rail(gameplay, TWO, FOUR), rail(gameplay, FOUR, TWO));
    }

    public Dock waterfront() { return waterfront; }
    public Dock plaza() { return plaza; }
    public Rail outbound() { return outbound; }
    public Rail inbound() { return inbound; }

    /** The staged service must independently match both sides of the existing fitted override. */
    public static boolean matchesFittedPair(Departure outbound, Departure inbound) {
        return matches(outbound, TWO, FOUR) && matches(inbound, FOUR, TWO);
    }

    private static boolean matches(Departure departure, Spec from, Spec to) {
        var dock = departure.from();
        var moby = dock.placement();
        return dock.stop() == from.stop() && departure.to().stop() == to.stop()
                && moby.row() == from.row() && moby.identityWord() == from.uid()
                && moby.classId() == RilgarTaxiDiscovery.CLASS_ID && moby.scale() == 1
                && moby.parameterIndex() == from.parameter() && PVAR.equals(dock.parameterDigest())
                && dock.cuboid().index() == from.cuboid() && from.cuboidDigest().equals(dock.cuboid().sha256())
                && dock.cuboid().rotation().x() == 0 && dock.cuboid().rotation().y() == 0
                && departure.arrival().index() == to.cuboid()
                && departure.path().index() == from.spline() && departure.path().points().size() == COUNT
                && from.splineDigest().equals(departure.path().sha256());
    }

    private static Dock dock(ByteBuffer game, Spec spec) throws AssetFormatException {
        int actors = game.getInt(0x44), cubes = game.getInt(0x60);
        require(slice(game, actors, 4).getInt(0) > spec.row()
                && slice(game, cubes, 4).getInt(0) > spec.cuboid(), "Missing taxi actor or cuboid");
        var actor = record(game, (long) actors + 16 + spec.row() * 0x78, 0x78);
        require(actor.getInt(0xc) == spec.uid() && actor.getInt(0x18) == 998
                && actor.getFloat(0x1c) == 1 && actor.getInt(0x58) == spec.parameter(), "Wrong taxi actor");
        var entry = record(game, (long) game.getInt(0x54) + spec.parameter() * 8, 8);
        require(entry.getInt(4) == 224 && entry.getInt(0) >= 0, "Wrong taxi PVAR record");
        var pvar = record(game, (long) game.getInt(0x58) + entry.getInt(0), 224);
        require(digest(pvar).equals(PVAR) && pvar.getInt(0x80 + spec.stop() * 4) == spec.cuboid()
                && pvar.getInt(spec.slot()) == spec.spline(), "Wrong taxi station or directed rail binding");
        var cube = record(game, (long) cubes + 16 + spec.cuboid() * 128, 128);
        require(digest(cube).equals(spec.cuboidDigest()) && cube.getFloat(0x70) == 0
                && cube.getFloat(0x74) == 0, "Unexpected taxi cuboid basis");
        return new Dock(spec.stop(), spec.row(), spec.uid(), spec.cuboid(), point(cube, 0x30), cube.getFloat(0x78));
    }

    private static Rail rail(ByteBuffer game, Spec from, Spec to) throws AssetFormatException {
        int paths = game.getInt(0x70);
        int base = record(game, (long) paths + 4, 4).getInt(0);
        int path = record(game, (long) paths + 16 + from.spline() * 4, 4).getInt(0);
        require(paths > 0 && base >= 0 && path >= 0, "Invalid taxi spline address");
        var spline = record(game, (long) paths + base + path, 16 + COUNT * 16);
        require(spline.getInt(0) == COUNT && digest(spline).equals(from.splineDigest()), "Unexpected directed taxi spline");
        var points = new ArrayList<Point>(COUNT);
        for (int i = 0; i < COUNT; i++) {
            int at = 16 + i * 16;
            points.add(new Point(point(spline, at), spline.getInt(at + 12)));
        }
        return new Rail(from.spline(), from.stop(), to.stop(), points);
    }

    private static ByteBuffer record(ByteBuffer game, long offset, int size) throws AssetFormatException {
        require(Rac1LevelBytes.fits(game, offset, size), "Taxi record falls outside gameplay");
        return slice(game, (int) offset, size);
    }

    private static Vec3 point(ByteBuffer bytes, int at) {
        return new Vec3(bytes.getFloat(at), bytes.getFloat(at + 4), bytes.getFloat(at + 8));
    }

    private static String digest(ByteBuffer bytes) {
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            sha.update(bytes.duplicate());
            return HexFormat.of().formatHex(sha.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
