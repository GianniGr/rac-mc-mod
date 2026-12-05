package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.*;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.*;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelDecode.checkpoint;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Authored overlay water strips; descriptor layouts in ReRAC ae1e343 world_animation.md §1. */
final class Rac1LevelWater {
    private static final int STRIP_SIZE = 0x60;
    private static final int RIPPLE_CLASS = 751;
    private static final int RIPPLE_PATCH_STRIDE = 0x1190;
    private static final int RIPPLE_PATCH_COUNT = 21;
    private static final WaterProfile NOVALIS = new WaterProfile(new Bounds(0, 0, 0, 512, 512, 160),
            Set.of(43, 44), List.of(
            new StripTable(676, 0x1e2fc0, 0x1e32a0, 8, WaterMotion.STATIC),
            new StripTable(678, 0x1e3380, 0x1e3660, 2, WaterMotion.STATIC),
            new StripTable(761, 0x1fbc80, 0x1fbf40, 4, WaterMotion.RAPIDS_BOB),
            new StripTable(1225, 0x202d80, 0x203040, 3, WaterMotion.DARK_POOL_BOB)),
            Map.of(676, WaterCoverage.AUTHORED_STRIPS, 678, WaterCoverage.AUTHORED_STRIPS,
                    761, WaterCoverage.AUTHORED_STRIPS, 1225, WaterCoverage.AUTHORED_STRIPS,
                    RIPPLE_CLASS, WaterCoverage.MASKED_RIPPLE_SURFACES));

    private Rac1LevelWater() {}

    private static WaterProfile profile(Rac1ArtLevel level) {
        return switch (level) {
            case NOVALIS -> NOVALIS;
            case ARIDIA, KERWAN, RILGAR_RACE_COURSE -> null;
        };
    }

    static Map<Integer, WaterCoverage> coverage(Rac1ArtLevel level, boolean hasLiquidGrid) {
        return switch (level) {
            case NOVALIS -> NOVALIS.coverage();
            case ARIDIA -> Map.of(AridiaLiquidMedia.CLASS_ID,
                    hasLiquidGrid ? WaterCoverage.AUTHORED_LIQUID_GRID : WaterCoverage.UNSUPPORTED_LIQUID_GRID);
            case KERWAN -> Map.of(994, WaterCoverage.UNSUPPORTED_LIQUID_GRID);
            case RILGAR_RACE_COURSE -> Map.of(RilgarSeaMedia.CLASS_ID,
                    hasLiquidGrid ? WaterCoverage.AUTHORED_LIQUID_GRID : WaterCoverage.UNSUPPORTED_LIQUID_GRID,
                    831, WaterCoverage.MASKED_RIPPLE_COVERAGE_ONLY);
        };
    }

    static List<Water> read(Rac1LevelMedia source, Rac1MediaLease lease, ByteBuffer placements,
                            Rac1LevelTextures textures) throws AssetFormatException, IOException {
        var profile = profile(source.profile().level());
        if (profile == null) return List.of();
        var overlay = overlay(source.overlay(lease));
        var result = new ArrayList<Water>();
        boolean ntsc = lease.revision() == Rac1DiscRevision.NTSC_U_V1_00;
        for (var table : profile.tables()) {
            requireController(placements, table.classId());
            int address = ntsc ? table.ntsc() : table.pal();
            for (int id = 0; id < table.count(); id++) {
                checkpoint(lease);
                result.add(strip(overlay, profile, table, address + id * STRIP_SIZE, id, textures));
            }
            if (table.classId() == 678) {
                requireController(placements, RIPPLE_CLASS);
                appendRipples(result, overlay, lease, ntsc, profile.bounds(), textures);
            }
        }
        return result;
    }

    private static void requireController(ByteBuffer placements, int classId) throws AssetFormatException {
        int matches = 0;
        for (int at = 0; at < placements.limit(); at += Rac1LevelMobys.STRIDE) {
            if (placements.getInt(at + 0x18) == classId) matches++;
        }
        require(matches == 1, "wrong water controller placement count for class " + classId);
    }

    private static void appendRipples(List<Water> result, List<Section> overlay, Rac1MediaLease lease,
                                      boolean ntsc, Bounds admitted, Rac1LevelTextures textures)
            throws AssetFormatException, IOException {
        int patches = ntsc ? 0x1e34c0 : 0x1e3780;
        var masks = section(overlay, ntsc ? 0x1fa590 : 0x1fa850, RIPPLE_PATCH_COUNT * Integer.BYTES);
        for (int id = 0; id < RIPPLE_PATCH_COUNT; id++) {
            checkpoint(lease);
            int mask = rippleMask(masks, id);
            if (mask == 0) continue;
            var header = section(overlay, patches + id * RIPPLE_PATCH_STRIDE, 0x20);
            float x = finite(header, 0) - 8, y = finite(header, 4) - 8, z = finite(header, 8);
            require(x >= admitted.minX() && x + 16 <= admitted.maxX() && y >= admitted.minY()
                    && y + 16 <= admitted.maxY() && z >= admitted.minZ() && z <= admitted.maxZ(),
                    "ripple patch coordinates outside the admitted level bounds");
            var water = rippleLayer(header, 0x18, 0x1d, -.0016f, id >= 13 && id <= 16 ? 0 : 1, textures);
            var reflection = rippleLayer(header, 0x14, 0x1c, 0, 0, textures);
            var vertices = new ArrayList<WaterVertex>(6 * Integer.bitCount(mask) - 2);
            Bounds extent = null;
            for (int tile = 0; tile < 16; tile++) {
                if ((mask & (1 << tile)) == 0) continue;
                float left = x + (tile & 3) * 4, top = y + (tile >> 2) * 4;
                var first = new WaterVertex(left, top, z, z, 0, 0);
                if (!vertices.isEmpty()) {
                    // Join tiles in the same draw without adding a face across a masked-out tile.
                    vertices.add(vertices.getLast());
                    vertices.add(first);
                }
                vertices.add(first);
                vertices.add(new WaterVertex(left, top + 4, z, z, 0, 1));
                vertices.add(new WaterVertex(left + 4, top, z, z, 1, 0));
                vertices.add(new WaterVertex(left + 4, top + 4, z, z, 1, 1));
                var tileBounds = new Bounds(left, top, z, left + 4, top + 4, z);
                extent = extent == null ? tileBounds : extent.union(tileBounds);
            }
            // Flat patch shading and scroll; the original heightfield simulation is separate.
            result.add(new Water(RIPPLE_CLASS, id, extent, vertices, List.of(water, reflection),
                    0xff8b8b8b, WaterMotion.FLAT_RIPPLE, 1, .03f, 0));
        }
    }

    static int rippleMask(ByteBuffer masks, int patch) {
        // The overlay table stores a 32-bit entry per patch. Only its low 16 bits select tiles.
        return masks.getInt(patch * Integer.BYTES) & 0xffff;
    }

    private static WaterLayer rippleLayer(ByteBuffer header, int textureOffset, int fixOffset,
                                           float speed, float directionT, Rac1LevelTextures textures)
            throws AssetFormatException {
        int fx = header.getInt(textureOffset);
        int fix = u8(header, fixOffset);
        require(fx >= 40 && fx <= 43 && fix <= 128, "invalid ripple texture or FIX");
        var texture = new TextureKey(TextureTable.FX, fx);
        textures.material(texture, false, false, 0, false);
        return new WaterLayer(texture, fix, speed, 1, directionT);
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

    static List<Section> overlay(ByteBuffer bytes) throws AssetFormatException {
        require(fits(bytes, 0, 16), "missing level overlay header");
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

    static ByteBuffer section(List<Section> sections, int address, int length) throws AssetFormatException {
        for (var section : sections) {
            long delta = (long) address - section.address();
            if (fits(section.data(), delta, length)) return slice(section.data(), (int) delta, length);
        }
        throw new AssetFormatException("Water descriptor reference outside overlay");
    }

    record Section(int address, ByteBuffer data) {}

    private record StripTable(int classId, int ntsc, int pal, int count, WaterMotion motion) {}

    private record WaterProfile(Bounds bounds, Set<Integer> textures, List<StripTable> tables,
                                Map<Integer, WaterCoverage> coverage) {}
}
