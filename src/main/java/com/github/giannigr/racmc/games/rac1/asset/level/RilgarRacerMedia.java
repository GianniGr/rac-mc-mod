package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.fits;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.slice;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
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

/** Class 717's L05 routes, decoded from a verified local image and held only in memory. */
public final class RilgarRacerMedia {
    public record Point(Vec3 position, int marker) {}
    public record Path(List<Point> points) {
        public Path { points = List.copyOf(points); }
    }

    public record Routes(Path line, List<Path> branches, List<Path> lanes) {
        public Routes {
            branches = List.copyOf(branches);
            lanes = List.copyOf(lanes);
        }
    }

    private record RetailPath(int index, int count, String digest) {}
    private record Racer(int row, int uid, RetailPath lane) {}

    // R43 measured these same digests on NTSC-U 1.00 and PAL 2.00. Each covers the header
    // and every XYZW point, including branch/jump markers. No route vertices are bundled.
    private static final RetailPath LINE = new RetailPath(37, 800,
            "51a4d7cb6451b28a3ae1d8052610a0f03cfa20ed3156241ad9f9144f5f43ee3f");
    private static final List<RetailPath> BRANCHES = List.of(
            new RetailPath(38, 100, "1adf555a971ae38d84b979d3a6053bb0e327cb6c6b879d2466069ebfd2a85ce8"),
            new RetailPath(39, 400, "6531770695ee0ebb9d8666a98a8f957984a700d29312fa9934b32f5a7c456f78"),
            new RetailPath(40, 100, "ee9f0c030da35b8d41f51e5c164ae450e0bb5e952598a2bdb594a0a37cfadac1"),
            new RetailPath(41, 100, "cf6bed96e6ae7845082bfadb8a4af6d15caf4608d1c45e8445f87cb4affcdcb2"));
    private static final List<Racer> RACERS = List.of(
            new Racer(1028, 104, new RetailPath(98, 20, "824661ec41fd594a8532b0b87e811cfe4154ed840b030042bef5f64cd643096c")),
            new Racer(1025, 102, new RetailPath(100, 20, "c576ff7652df4db907c526c3032e15f1ff36c51128b8cdeda602b7891ad36925")),
            new Racer(1026, 101, new RetailPath(102, 20, "2c90d8fd5297101c9c533f8eb75227385695ab9ceb3a2286a6f6a9bb242974f8")),
            new Racer(1027, 103, new RetailPath(99, 20, "aaed37ad968af68307179c673e1bea756f06dc0341d63d31b9adaff3238eee9d")));
    private static final int PATH_COUNT = 103;
    private static final int VECTOR_BYTES = 16;

    private RilgarRacerMedia() {}

    public static Routes load(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        var level = Rac1ArtLevel.RILGAR_RACE_COURSE;
        var game = Rac1LevelMedia.readGameplay(lease, level);
        var placements = Rac1LevelDecode.table(game, 0x44, Rac1LevelProfile.of(level).mobys(), Rac1LevelMobys.STRIDE);
        var board = controls(game, placements, 315, 439, 1, 0x60);
        require(board.getInt(0x40) == RACERS.size(), "Unexpected L05 board racer count");
        var paths = pathSection(game);
        var branches = new ArrayList<Path>();
        for (var branch : BRANCHES) branches.add(readRetailPath(paths, branch, 2));
        var lanes = new ArrayList<Path>();
        for (int i = 0; i < RACERS.size(); i++) {
            var racer = RACERS.get(i);
            require(board.getInt(0x2c + i * 4) == racer.row(), "Unexpected L05 board racer link");
            var control = controls(game, placements, racer.row(), 717, racer.uid(), 0x280);
            require(control.getInt(0x250) == i && control.getInt(0x220) == LINE.index()
                    && control.getInt(0x234) == racer.lane().index(), "Unexpected L05 class-717 route binding");
            for (int j = 0; j < BRANCHES.size(); j++) {
                require(control.getInt(0x224 + j * 4) == BRANCHES.get(j).index(),
                        "Unexpected L05 class-717 branch binding");
            }
            lanes.add(readRetailPath(paths, racer.lane(), 0));
        }
        var routes = new Routes(readRetailPath(paths, LINE, BRANCHES.size()), branches, lanes);
        lease.checkValid();
        return routes;
    }

    private static ByteBuffer controls(ByteBuffer game, ByteBuffer placements, int row, int type, int uid, int length)
            throws AssetFormatException {
        var actor = slice(placements, row * Rac1LevelMobys.STRIDE, Rac1LevelMobys.STRIDE);
        require(actor.getInt(0x18) == type && actor.getInt(0xc) == uid, "Unexpected L05 race placement");
        int index = actor.getInt(0x58);
        long entry = game.getInt(0x54) + (long) index * 8;
        int data = game.getInt(0x58);
        require(index >= 0 && fits(game, entry, 8) && entry + 8 <= data, "Invalid L05 race controls index");
        int offset = game.getInt((int) entry);
        long at = (long) data + offset;
        require(offset >= 0 && game.getInt((int) entry + 4) == length && fits(game, at, length),
                "Invalid L05 race controls range");
        return slice(game, (int) at, length);
    }

    private static ByteBuffer pathSection(ByteBuffer game) throws AssetFormatException {
        require(fits(game, 0x70, 4), "Missing L05 path section");
        int at = game.getInt(0x70);
        require(fits(game, at, VECTOR_BYTES), "Missing L05 path header");
        require(game.getInt(at) == PATH_COUNT, "Unexpected L05 path count");
        int offset = game.getInt(at + 4);
        int size = game.getInt(at + 8);
        require(offset >= VECTOR_BYTES + PATH_COUNT * 4 && fits(game, at, (long) offset + size) && size >= 0,
                "Invalid L05 path data extent");
        return slice(game, at, offset + size);
    }

    private static Path readRetailPath(ByteBuffer section, RetailPath path, int maxMarker) throws AssetFormatException {
        var bytes = pathBytes(section, path.index(), path.count());
        require(path.digest().equals(digest(bytes)), "Unverified L05 path " + path.index());
        return decodePoints(bytes, path.count(), maxMarker);
    }

    static ByteBuffer pathBytes(ByteBuffer section, int index, int count) throws AssetFormatException {
        int data = section.getInt(4);
        int offset = section.getInt(VECTOR_BYTES + index * 4);
        long start = (long) data + offset;
        int length = VECTOR_BYTES + count * VECTOR_BYTES;
        require(offset >= 0 && fits(section, start, length), "Invalid L05 path range");
        var path = slice(section, (int) start, length);
        require(path.getInt(0) == count, "Unexpected L05 path point count");
        return path;
    }

    static Path decodePoints(ByteBuffer bytes, int count, int maxMarker) throws AssetFormatException {
        var points = new ArrayList<Point>(count);
        for (int i = 0; i < count; i++) {
            int at = VECTOR_BYTES + i * VECTOR_BYTES;
            float x = bytes.getFloat(at), y = bytes.getFloat(at + 4), z = bytes.getFloat(at + 8);
            float marker = bytes.getFloat(at + 12);
            require(Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z)
                    && marker == (int) marker && marker >= -1 && marker <= maxMarker, "Invalid L05 racer point");
            var point = RilgarCourseTransform.sourceToWorld(x, y, z);
            points.add(new Point(point, (int) marker));
        }
        return new Path(points);
    }

    private static String digest(ByteBuffer data) {
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            sha.update(data.duplicate());
            return HexFormat.of().formatHex(sha.digest());
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }
}
