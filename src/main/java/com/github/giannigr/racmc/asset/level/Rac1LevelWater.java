package com.github.giannigr.racmc.asset.level;

import static com.github.giannigr.racmc.asset.level.Rac1LevelArt.*;
import static com.github.giannigr.racmc.asset.level.Rac1LevelBytes.*;
import static com.github.giannigr.racmc.asset.level.Rac1LevelDecode.checkpoint;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Authored overlay water strips; descriptor layouts in ReRAC ae1e343 world_animation.md §1. */
final class Rac1LevelWater {
    private static final int STRIP_SIZE = 0x60;
    private static final WaterProfile NOVALIS = new WaterProfile(new Bounds(0, 0, 0, 512, 512, 160),
            Set.of(43, 44), List.of(
            new StripTable(676, 0x1e2fc0, 0x1e32a0, 8, WaterMotion.STATIC),
            new StripTable(678, 0x1e3380, 0x1e3660, 2, WaterMotion.STATIC),
            new StripTable(761, 0x1fbc80, 0x1fbf40, 4, WaterMotion.RAPIDS_BOB),
            new StripTable(1225, 0x202d80, 0x203040, 3, WaterMotion.DARK_POOL_BOB)),
            Map.of(676, WaterCoverage.AUTHORED_STRIPS, 678, WaterCoverage.AUTHORED_STRIPS,
                    761, WaterCoverage.AUTHORED_STRIPS, 1225, WaterCoverage.AUTHORED_STRIPS,
                    751, WaterCoverage.UNSUPPORTED_RIPPLE_SIMULATION));

    private Rac1LevelWater() {}

    private static WaterProfile profile(Rac1ArtLevel level) {
        return switch (level) {
            case NOVALIS -> NOVALIS;
            case KERWAN, RILGAR_RACE_COURSE -> null;
        };
    }

    static Map<Integer, WaterCoverage> coverage(Rac1ArtLevel level) {
        return switch (level) {
            case NOVALIS -> NOVALIS.coverage();
            case KERWAN -> Map.of(994, WaterCoverage.UNSUPPORTED_LIQUID_GRID);
            case RILGAR_RACE_COURSE -> Map.of();
        };
    }

    static List<Water> read(Rac1LevelMedia source, Rac1MediaLease lease, ByteBuffer placements,
                            Rac1LevelTextures textures) throws AssetFormatException, IOException {
        var profile = profile(source.profile().level());
        if (profile == null) return List.of();
        var overlay = overlay(source.overlay(lease));
        var result = new ArrayList<Water>();
        for (var table : profile.tables()) {
            int matches = 0;
            for (int at = 0; at < placements.limit(); at += Rac1LevelMobys.STRIDE) {
                if (placements.getInt(at + 0x18) == table.classId()) matches++;
            }
            require(matches == 1, "wrong water controller placement count for class " + table.classId());
            int address = lease.revision() == Rac1DiscRevision.NTSC_U_V1_00 ? table.ntsc() : table.pal();
            for (int id = 0; id < table.count(); id++) {
                checkpoint(lease);
                result.add(strip(overlay, profile, table, address + id * STRIP_SIZE, id, textures));
            }
        }
        return result;
    }

    private static Water strip(List<Section> overlay, WaterProfile profile, StripTable table, int address, int id,
                               Rac1LevelTextures textures) throws AssetFormatException {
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
            var admitted = profile.bounds();
            require(x >= admitted.minX() && x <= admitted.maxX() && y >= admitted.minY() && y <= admitted.maxY()
                    && Math.min(z0, z1) >= admitted.minZ() && Math.max(z0, z1) <= admitted.maxZ(),
                    "water strip coordinates outside the admitted level bounds");
            vertices.add(new WaterVertex(x, y, z0, z1, finite(uv, i * 8), finite(uv, i * 8 + 4)));
            var vertexBounds = new Bounds(x, y, Math.min(z0, z1), x, y, Math.max(z0, z1));
            extent = extent == null ? vertexBounds : extent.union(vertexBounds);
        }
        var layers = new ArrayList<WaterLayer>(2);
        for (int i = 0; i < 2; i++) {
            int fx = desc.getInt(0x34 + i * 4);
            int fix = u8(desc, 0x3c + i);
            require(profile.textures().contains(fx) && fix <= 128, "invalid water texture or FIX");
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

    private static List<Section> overlay(ByteBuffer bytes) throws AssetFormatException {
        int entry = bytes.getInt(12);
        var sections = new ArrayList<Section>(8);
        int at = 0;
        while (fits(bytes, at, 16) && bytes.getInt(at + 12) == entry) {
            int destination = bytes.getInt(at), length = bytes.getInt(at + 4), type = bytes.getInt(at + 8);
            require(sections.size() < 32 && destination > 0 && length > 0 && (type == 1 || type == 8)
                    && fits(bytes, at + 16, length), "invalid level overlay section");
            sections.add(new Section(destination, slice(bytes, at + 16, length)));
            at += 16 + length;
        }
        require(!sections.isEmpty(), "empty level overlay");
        return sections;
    }

    private static ByteBuffer section(List<Section> sections, int address, int length) throws AssetFormatException {
        for (var section : sections) {
            long delta = (long) address - section.address();
            if (fits(section.data(), delta, length)) return slice(section.data(), (int) delta, length);
        }
        throw new AssetFormatException("Water descriptor reference outside overlay");
    }

    private record Section(int address, ByteBuffer data) {}

    private record StripTable(int classId, int ntsc, int pal, int count, WaterMotion motion) {}

    private record WaterProfile(Bounds bounds, Set<Integer> textures, List<StripTable> tables,
                                Map<Integer, WaterCoverage> coverage) {}
}
