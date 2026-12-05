package com.github.giannigr.racmc.games.rac1.asset.shiptravel;

import static com.github.giannigr.racmc.games.rac1.asset.shiptravel.TransitionArchive.require;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudImporter;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.CanopyGeometry;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.CanopyQuad;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.Vec4;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.TransitionArchive.Data;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The native flight callback's non-code boot tables. The same geometry is present in the
 * Novalis overlay at NTSC 0x1605e0 / PAL 0x160660. Format and class ordering checked against
 * ReRAC ae1e343 (fx_draw.rs), OpenRAC 84bd565 (space.c and the regional function map), and both
 * verified retail discs. The transition archive supplies FX1 and the posed socket separately.
 */
final class CanopySource {
    private static final int NTSC_TABLE = 0x160520;
    private static final int PAL_TABLE = 0x160620;
    private static final int ELF_LIMIT = 2 * 1024 * 1024;
    private static final int RECORD_BYTES = 16;
    private static final int[] POINT_COUNTS = {39, 49, 42};
    private static final int[] QUAD_COUNTS = {24, 48, 30};

    private CanopySource() {}

    static List<CanopyGeometry> read(Rac1MediaLease lease) throws IOException {
        boolean pal = lease.revision() == Rac1DiscRevision.PAL_V2_00;
        byte[] executable = lease.readFile(pal ? "SCES_509.16" : "SCUS_971.99", ELF_LIMIT);
        return decode(executable, pal ? PAL_TABLE : NTSC_TABLE);
    }

    static List<CanopyGeometry> decode(byte[] executable, int address) throws IOException {
        require(executable.length <= ELF_LIMIT, "canopy ELF extent");
        try {
            var table = new Data(Rac1HudImporter.elfRange(executable, address, 6 * 16));
            var ships = new ArrayList<CanopyGeometry>(3);
            for (int i = 0; i < POINT_COUNTS.length; i++) {
                // Six parallel tables indexed by class - 530. Slot 0 is not part of this flight.
                int slot = (i + 1) * 4;
                int pointCount = table.i32(0x10 + slot);
                int quadCount = table.i32(0x20 + slot);
                require(pointCount == POINT_COUNTS[i] && quadCount == QUAD_COUNTS[i], "canopy counts");
                var normals = vectors(executable, table.i32(0x30 + slot), pointCount);
                var points = vectors(executable, table.i32(0x40 + slot), pointCount);
                var elements = new Data(Rac1HudImporter.elfRange(executable, table.i32(0x50 + slot),
                        quadCount * RECORD_BYTES));
                var quads = new ArrayList<CanopyQuad>(quadCount);
                for (int at = 0; at < elements.size(); at += RECORD_BYTES) {
                    int a = elements.u16(at);
                    int b = elements.u16(at + 4);
                    int c = elements.u16(at + 8);
                    int d = elements.u16(at + 12);
                    require(a < pointCount && b < pointCount && c < pointCount && d < pointCount,
                            "canopy topology index");
                    quads.add(new CanopyQuad(a, b, c, d));
                }
                ships.add(new CanopyGeometry(points, normals, quads, table.i32(slot)));
            }
            return List.copyOf(ships);
        } catch (AssetFormatException ex) {
            throw new IOException("Invalid canopy ELF data window", ex);
        }
    }

    private static List<Vec4> vectors(byte[] executable, int address, int count) throws IOException, AssetFormatException {
        var records = new Data(Rac1HudImporter.elfRange(executable, address, count * RECORD_BYTES));
        var vectors = new ArrayList<Vec4>(count);
        for (int at = 0; at < records.size(); at += RECORD_BYTES) {
            vectors.add(new Vec4(records.f32(at), records.f32(at + 4), records.f32(at + 8), records.f32(at + 12)));
        }
        return vectors;
    }
}
