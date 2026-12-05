package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.fits;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.slice;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Verified L05 source and receiver placements; reading the links does not enroll any mechanism. */
public final class RilgarFloorButtonMedia {
    private static final Rac1ArtLevel LEVEL = Rac1ArtLevel.RILGAR_RACE_COURSE;
    private static final List<Rows> ENROLLED = List.of(
            new Rows(new Row(1071, 25, 830), new Row(1333, 249, 895), new Row(1334, 250, 895)),
            new Rows(new Row(1072, 26, 830), new Row(1335, 252, 895), new Row(1336, 253, 895)));

    public record Pair(Rac1MobyPlacement button, Rac1MobyPlacement mirroredLeaf, Rac1MobyPlacement plainLeaf) {}
    private record Row(int index, int uid, int type) {
        boolean matches(int index, int type) { return this.index == index && this.type == type; }
    }
    private record Rows(Row button, Row mirrored, Row plain) {}

    private RilgarFloorButtonMedia() {}

    public static List<Pair> read(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        var source = Rac1LevelMedia.read(lease, LEVEL);
        var pairs = decode(source.gameplay(), Rac1MobyPlacement.table(source));
        lease.checkValid();
        return pairs;
    }

    static List<Pair> decode(ByteBuffer gameplay, ByteBuffer rows) throws AssetFormatException {
        var pairs = new ArrayList<Pair>(ENROLLED.size());
        for (var pair : ENROLLED) pairs.add(pair(gameplay, rows, pair));
        return List.copyOf(pairs);
    }

    /** Bounded presentation selection; actual drawing still requires a matching accepted frame. */
    public static boolean isBoundPart(int row, int type) {
        return ENROLLED.stream().anyMatch(pair -> pair.button.matches(row, type)
                || pair.mirrored.matches(row, type) || pair.plain.matches(row, type));
    }

    private static Pair pair(ByteBuffer gameplay, ByteBuffer rows, Rows pair) throws AssetFormatException {
        var button = placement(rows, pair.button);
        int buttonRow = pair.button.index;
        var parameters = pvar(gameplay, rows, buttonRow, 16);
        require(parameters.getInt(0) == -1 && parameters.getFloat(4) == 0 && parameters.getInt(8) == 0,
                "Unexpected Rilgar floor-button path or mission condition at " + buttonRow);
        var mirrored = leaf(gameplay, rows, pair.mirrored, buttonRow, 1);
        var plain = leaf(gameplay, rows, pair.plain, buttonRow, 0);
        var a = mirrored.sourcePose();
        var b = plain.sourcePose();
        require(Math.abs(a.x() - b.x()) <= 1e-4 && Math.abs(a.y() - b.y()) <= 1e-4
                && Math.abs(a.z() - b.z()) <= 1e-4, "Rilgar flap pair does not share a pivot");
        return new Pair(button, mirrored, plain);
    }

    private static Rac1MobyPlacement leaf(ByteBuffer gameplay, ByteBuffer rows, Row row, int button, int side)
            throws AssetFormatException {
        var placement = placement(rows, row);
        var parameters = pvar(gameplay, rows, row.index, 80);
        require(parameters.getInt(0) == side && parameters.getInt(8) == button,
                "Unexpected Rilgar flap side or floor-button link at " + row.index);
        return placement;
    }

    private static Rac1MobyPlacement placement(ByteBuffer rows, Row row) throws AssetFormatException {
        var placement = Rac1MobyPlacement.decode(LEVEL, rows, row.index);
        require(placement.classId() == row.type && rows.getInt(row.index * Rac1LevelMobys.STRIDE + 0x0c) == row.uid,
                "Unexpected Rilgar mechanism placement at " + row.index);
        return placement;
    }

    private static ByteBuffer pvar(ByteBuffer gameplay, ByteBuffer rows, int row, int expectedSize)
            throws AssetFormatException {
        int index = rows.getInt(row * Rac1LevelMobys.STRIDE + 0x58);
        require(fits(gameplay, 0x54, 8), "Missing Rilgar pvar section pointers");
        int table = gameplay.getInt(0x54);
        int base = gameplay.getInt(0x58);
        long entry = table + 8L * index;
        require(index >= 0 && table > 0 && entry + 8 <= base && fits(gameplay, entry, 8),
                "Invalid Rilgar pvar entry at " + row);
        int offset = gameplay.getInt((int) entry);
        int size = gameplay.getInt((int) entry + 4);
        long start = base + (long) offset;
        require(offset >= 0 && size == expectedSize && fits(gameplay, start, size),
                "Invalid Rilgar pvar extent at " + row);
        return slice(gameplay, (int) start, size);
    }
}
