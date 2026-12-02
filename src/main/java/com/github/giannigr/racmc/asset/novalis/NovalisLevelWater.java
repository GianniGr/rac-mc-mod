package com.github.giannigr.racmc.asset.novalis;

import static com.github.giannigr.racmc.asset.novalis.NovalisLevelArt.*;
import static com.github.giannigr.racmc.asset.novalis.NovalisLevelDecode.*;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.fits;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.slice;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.u8;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.view;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.disc.DiscFormatException;
import com.github.giannigr.racmc.disc.Rac1DiscTables;
import com.github.giannigr.racmc.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Level 01 overlay water strips; descriptor layouts in ReRAC ae1e343 world_animation.md §1. */
final class NovalisLevelWater {
    private static final int STRIP_SIZE = 0x60;
    private static final int MAX_OVERLAY_BYTES = 2 * 1024 * 1024;
    private static final List<StripTable> TABLES = List.of(
            new StripTable(676, 0x1e2fc0, 0x1e32a0, 8, WaterMotion.STATIC),
            new StripTable(678, 0x1e3380, 0x1e3660, 2, WaterMotion.STATIC),
            new StripTable(761, 0x1fbc80, 0x1fbf40, 4, WaterMotion.RAPIDS_BOB),
            new StripTable(1225, 0x202d80, 0x203040, 3, WaterMotion.DARK_POOL_BOB));

    private NovalisLevelWater() {}

    static List<Water> read(NovalisRoomMedia source, Rac1MediaLease lease, NovalisLevelTextures textures)
            throws AssetFormatException, DiscFormatException, IOException {
        var placements = NovalisRoomProps.placements(source.gameplay());
        var overlay = overlay(lease);
        var result = new ArrayList<Water>(17);
        for (var table : TABLES) {
            int matches = 0;
            for (int at = 0; at < placements.limit(); at += 0x78) {
                if (placements.getInt(at + 0x18) == table.classId()) matches++;
            }
            require(matches == 1, "wrong water controller placement count for class " + table.classId());
            int address = lease.revision() == Rac1DiscRevision.NTSC_U_V1_00 ? table.ntsc() : table.pal();
            for (int id = 0; id < table.count(); id++) {
                checkpoint(lease);
                result.add(strip(overlay, table, address + id * STRIP_SIZE, id, textures));
            }
        }
        return result;
    }

    private static Water strip(List<Section> overlay, StripTable table, int address, int id,
                               NovalisLevelTextures textures) throws AssetFormatException {
        var desc = section(overlay, address, STRIP_SIZE);
        int count = desc.getInt(0x0c);
        require(count >= 3 && count <= 128, "invalid water strip vertex count");
        var pos = section(overlay, desc.getInt(0), count * 16);
        var uv = section(overlay, desc.getInt(4), count * 8);
        section(overlay, desc.getInt(8), 16);
        require(table.motion() != WaterMotion.RAPIDS_BOB || count % 4 == 0,
                "rapids strip does not contain paired rungs");
        var vertices = new ArrayList<WaterVertex>(count);
        Bounds extent = null;
        for (int i = 0; i < count; i++) {
            float x = finite(pos, i * 16), y = finite(pos, i * 16 + 4);
            float z0 = finite(pos, i * 16 + 8), z1 = finite(pos, i * 16 + 12);
            if (table.motion() == WaterMotion.RAPIDS_BOB) {
                // Retail class 761's one-time initializer expands the dormant Z1 channel, then
                // alternates opposing offsets for the two corners of each consecutive rung.
                float bias = (i + i / 2 + id) % 2 == 0 ? -0.05f : 0.05f;
                z1 = z0 - 0.45f - bias;
                z0 = z0 - 0.45f + bias;
            }
            require(x >= 0 && x <= 512 && y >= 0 && y <= 512 && z0 >= 0 && z0 <= 160
                    && z1 >= 0 && z1 <= 160, "water strip coordinates outside Level 01");
            vertices.add(new WaterVertex(x, y, z0, z1, finite(uv, i * 8), finite(uv, i * 8 + 4)));
            var vertexBounds = new Bounds(x, y, Math.min(z0, z1), x, y, Math.max(z0, z1));
            extent = extent == null ? vertexBounds : extent.union(vertexBounds);
        }
        var layers = new ArrayList<WaterLayer>(2);
        for (int i = 0; i < 2; i++) {
            int fx = desc.getInt(0x34 + i * 4);
            int fix = u8(desc, 0x3c + i);
            require((fx == 43 || fx == 44) && fix <= 128, "invalid water texture or FIX");
            var texture = new TextureKey(TextureTable.FX, fx);
            textures.material(texture, false, false, 0, false);
            layers.add(new WaterLayer(texture, fix, finite(desc, 0x10 + i * 4),
                    finite(desc, 0x20 + i * 8), finite(desc, 0x24 + i * 8)));
        }
        int rgba = desc.getInt(0x30);
        int argb = rgba & 0xff00ff00 | (rgba & 255) << 16 | rgba >>> 16 & 255;
        int step = desc.getInt(0x1c);
        float blend = finite(desc, 0x5c), wobble = finite(desc, 0x18);
        require(step == 1 && blend >= 0 && blend <= 1 && wobble >= 0 && wobble <= 1,
                "invalid water animation state");
        return new Water(table.classId(), id, extent, vertices, layers, argb, table.motion(), blend, wobble, step);
    }

    private static float finite(ByteBuffer bytes, int at) throws AssetFormatException {
        float result = bytes.getFloat(at);
        require(Float.isFinite(result), "non-finite water descriptor field");
        return result;
    }

    private static List<Section> overlay(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, IOException {
        var tables = Rac1DiscTables.read(lease);
        long sector = tables.levelSector(1);
        require(sector > 0, "missing Level 01 sector for water overlay");
        var header = Rac1LevelHeader.read(lease, sector);
        require(header.id() == 1 && header.dataSector() > 0 && header.dataSectors() <= 10_000,
                "invalid Level 01 water overlay container");
        long base = header.dataSector() * 2048L;
        var container = view(lease.readBytes(base, 8));
        int offset = container.getInt(0), size = container.getInt(4);
        require(offset >= 0x58 && size > 16 && size <= MAX_OVERLAY_BYTES
                && (long) offset + size <= header.dataSectors() * 2048L
                && base + offset <= lease.imageSizeBytes() - size, "invalid Level 01 overlay range");
        var bytes = view(lease.readBytes(base + offset, size));
        int entry = bytes.getInt(12);
        var sections = new ArrayList<Section>(8);
        int at = 0;
        while (fits(bytes, at, 16) && bytes.getInt(at + 12) == entry) {
            int destination = bytes.getInt(at), length = bytes.getInt(at + 4), type = bytes.getInt(at + 8);
            require(sections.size() < 32 && destination > 0 && length > 0 && (type == 1 || type == 8)
                    && fits(bytes, at + 16, length), "invalid Level 01 overlay section");
            sections.add(new Section(destination, slice(bytes, at + 16, length)));
            at += 16 + length;
        }
        require(!sections.isEmpty(), "empty Level 01 overlay");
        return sections;
    }

    private static ByteBuffer section(List<Section> sections, int address, int length) throws AssetFormatException {
        for (var section : sections) {
            long delta = (long) address - section.address();
            if (fits(section.data(), delta, length)) return slice(section.data(), (int) delta, length);
        }
        throw new AssetFormatException("Novalis water descriptor reference outside overlay");
    }

    private record Section(int address, ByteBuffer data) {}

    private record StripTable(int classId, int ntsc, int pal, int count, WaterMotion motion) {}
}
