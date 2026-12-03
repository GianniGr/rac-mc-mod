package com.github.giannigr.racmc.asset.level;

import static com.github.giannigr.racmc.asset.level.Rac1LevelBytes.*;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.disc.DiscFormatException;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.novalis.waterworks.WaterworksRoute;
import com.github.giannigr.racmc.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Reads only the enrolled Waterworks gameplay rows from verified level 01. */
public final class NovalisWaterworksMedia {
    private NovalisWaterworksMedia() {}

    public static WaterworksRoute read(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        var source = Rac1LevelMedia.read(lease, Rac1ArtLevel.NOVALIS);
        var gameplay = source.gameplay();
        var rows = Rac1LevelDecode.table(gameplay, 0x44, source.profile().mobys(), Rac1LevelMobys.STRIDE);
        var flow = pvar(gameplay, rows, 691, 679, 0x74);
        require(flow.getInt(0x70) == 2 && flow.getInt(0) == 43 && flow.getInt(4) == 44
                && flow.getFloat(0x64) == 12, "Unexpected Waterworks flow binding");
        return new WaterworksRoute(List.of(path(gameplay, 43, 236), path(gameplay, 44, 21)));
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
