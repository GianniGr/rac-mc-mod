package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.*;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSky.*;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1CoreIndex;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.TreeMap;

/**
 * RaC1 level-core sky only. Format: ReRAC ae1e343, {@code docs/formats/shrub_sky_rac1.md}
 * lines 424–565 and {@code crates/rc-formats/src/sky.rs} lines 188–298.
 */
final class Rac1SkyDecoder {
    private static final int HEADER_SIZE = 0x40;
    private static final int SHELL_HEADER_SIZE = 0x10;
    private static final int CLUSTER_HEADER_SIZE = 0x20;
    private final ByteBuffer block;
    private final TreeMap<Integer, Integer> occupied = new TreeMap<>();

    private Rac1SkyDecoder(ByteBuffer block) {
        this.block = block;
    }

    record Intake(Optional<Rac1LevelSky> sky, boolean malformed) {}

    static Intake read(Rac1ArtLevel level, Rac1CoreIndex index, byte[] core, ByteBuffer gameplay) {
        try {
            var range = index.skyRange(core.length);
            if (range.isEmpty()) return new Intake(Optional.empty(), false);
            var span = range.get();
            var block = slice(view(core), span.offset(), span.size());
            return new Intake(Optional.of(new Rac1SkyDecoder(block).decode(level, gameplay)), false);
        } catch (AssetFormatException | DiscFormatException malformed) {
            return new Intake(Optional.empty(), true);
        }
    }

    private Rac1LevelSky decode(Rac1ArtLevel level, ByteBuffer gameplay) throws AssetFormatException {
        require(fits(block, 0, HEADER_SIZE), "truncated sky header");
        int shellCount = block.getShort(6);
        require(shellCount >= 0 && shellCount <= 8, "invalid sky shell count");
        int textureCount = block.getShort(0xc);
        require(textureCount >= 0 && textureCount <= 256, "invalid sky texture count");
        var fx = fx(level, textureCount);
        var textures = textures(textureCount);
        var shells = new ArrayList<Shell>(shellCount);
        for (int i = 0; i < shellCount; i++) {
            shells.add(shell(block.getInt(0x20 + i * 4), textureCount, rotationPeriod(level, i)));
        }
        // The overlay, not SkyHeader.clear_screen, controls clearing after the first frame.
        return new Rac1LevelSky(backdrop(gameplay), level == Rac1ArtLevel.RILGAR_RACE_COURSE,
                shells, textures, fx);
    }

    private static int backdrop(ByteBuffer gameplay) throws AssetFormatException {
        // ReRAC ae1e343, crates/rc-engine/src/game_camera.rs:285–294, level_background.
        // Read settings in the same regional gameplay section used for fog, three s32 RGB words.
        require(fits(gameplay, 0, 4), "missing sky backdrop settings pointer");
        int settings = gameplay.getInt(0);
        require(settings > 0 && fits(gameplay, settings, 12), "missing sky backdrop settings");
        int r = gameplay.getInt(settings);
        int g = gameplay.getInt(settings + 4);
        int b = gameplay.getInt(settings + 8);
        require(((r | g | b) & ~0xff) == 0, "invalid sky backdrop channels");
        return r << 16 | g << 8 | b;
    }

    private Fx fx(Rac1ArtLevel level, int textureCount) throws AssetFormatException {
        int initialSprites = block.getShort(8);
        int capacity = block.getShort(0xa);
        int fxCount = block.getShort(0xe);
        require(initialSprites >= 0 && initialSprites <= capacity && fxCount >= 0, "invalid sky FX counts");
        if (capacity > 0) claim(block.getInt(0x1c), capacity * 0x20, "sprite scratch");
        var slots = new ArrayList<Integer>(fxCount);
        if (fxCount > 0) {
            var list = claim(block.getInt(0x18), fxCount, "FX texture list");
            for (int i = 0; i < fxCount; i++) {
                int slot = u8(list, i);
                require(slot < textureCount, "invalid sky FX texture slot");
                slots.add(slot);
            }
        }
        // ReRAC ae1e343, rc-game/src/sky_stars.rs:165–178. The pass is overlay code, not a mesh.
        OptionalInt beforeShell = capacity == 0 ? OptionalInt.empty() : switch (level) {
            case ARIDIA -> OptionalInt.of(2);
            case RILGAR_RACE_COURSE -> OptionalInt.of(1);
            default -> OptionalInt.empty();
        };
        return new Fx(slots, initialSprites, capacity, beforeShell);
    }

    private List<Texture> textures(int count) throws AssetFormatException {
        if (count == 0) return List.of();
        var defs = claim(block.getInt(0x10), count * 0x10, "texture definitions");
        int base = block.getInt(0x14);
        require(base >= HEADER_SIZE && base < block.limit(), "invalid sky texture data base");
        var textures = new ArrayList<Texture>(count);
        var palettes = new HashMap<Integer, int[]>();
        var indices = new HashMap<Integer, byte[]>();
        for (int i = 0; i < count; i++) {
            int at = i * 0x10;
            int paletteAt = textureOffset(base, defs.getInt(at));
            int pixelsAt = textureOffset(base, defs.getInt(at + 4));
            int width = defs.getInt(at + 8), height = defs.getInt(at + 0xc);
            require(gsTextureDimension(width) && gsTextureDimension(height), "invalid sky texture dimensions");
            int pixelCount = width * height;
            var palette = palettes.get(paletteAt);
            if (palette == null) {
                palette = palette(claim(paletteAt, 1024, "texture palette"));
                palettes.put(paletteAt, palette);
            }
            var pixels = indices.get(pixelsAt);
            if (pixels == null) {
                var span = claim(pixelsAt, pixelCount, "texture pixels");
                pixels = new byte[pixelCount];
                span.get(pixels);
                indices.put(pixelsAt, pixels);
            }
            require(pixels.length == pixelCount, "inconsistent aliased sky texture extent");
            textures.add(new Texture(width, height, pixels, palette));
        }
        return textures;
    }

    private int textureOffset(int base, int offset) throws AssetFormatException {
        require(offset >= 0 && offset < block.limit() - base, "invalid sky texture offset");
        return base + offset;
    }

    private static boolean gsTextureDimension(int size) {
        return size > 0 && size <= 1024 && Integer.bitCount(size) == 1;
    }

    private static int[] palette(ByteBuffer bytes) {
        int[] colors = new int[256];
        for (int i = 0; i < colors.length; i++) {
            int stored = (i & ~0x18) | (i & 8) << 1 | (i & 16) >> 1;
            int abgr = bytes.getInt(stored * 4);
            colors[i] = (abgr & 0xff00ff00) | (abgr & 0xff) << 16 | (abgr >>> 16 & 0xff);
        }
        return colors;
    }

    private Shell shell(int start, int textureCount, int period) throws AssetFormatException {
        require(start >= HEADER_SIZE && fits(block, start, SHELL_HEADER_SIZE), "invalid sky shell pointer");
        int count = block.getInt(start);
        int flags = block.getInt(start + 4);
        require(count >= 0 && count <= 10000, "invalid sky cluster count");
        var header = claim(start, SHELL_HEADER_SIZE + count * CLUSTER_HEADER_SIZE, "shell and cluster headers");
        var clusters = new ArrayList<Cluster>(count);
        for (int i = 0; i < count; i++) {
            clusters.add(cluster(header, SHELL_HEADER_SIZE + i * CLUSTER_HEADER_SIZE, flags != 0, textureCount));
        }
        return new Shell(flags, period, clusters);
    }

    private Cluster cluster(ByteBuffer header, int at, boolean gouraud, int textureCount) throws AssetFormatException {
        var sphere = new Sphere(header.getFloat(at), header.getFloat(at + 4),
                header.getFloat(at + 8), header.getFloat(at + 0xc));
        require(Float.isFinite(sphere.x()) && Float.isFinite(sphere.y()) && Float.isFinite(sphere.z())
                && Float.isFinite(sphere.radius()) && sphere.radius() >= 0, "invalid sky cluster sphere");
        int vertexCount = header.getShort(at + 0x14);
        int faceCount = header.getShort(at + 0x16);
        require(vertexCount >= 0 && vertexCount <= 256 && faceCount >= 0, "invalid sky cluster counts");
        int dataSize = header.getShort(at + 0x1e);
        require(dataSize % 0x10 == 0, "unaligned sky cluster DMA size");
        var data = claim(header.getInt(at + 0x10), dataSize, "cluster data");
        var vertices = slice(data, header.getShort(at + 0x18), vertexCount * 8);
        var attrs = slice(data, header.getShort(at + 0x1a), vertexCount * 4);
        var faces = slice(data, header.getShort(at + 0x1c), faceCount * 4);
        var positions = new ArrayList<Vertex>(vertexCount);
        for (int i = 0; i < vertices.limit(); i += 8) {
            positions.add(new Vertex(vertices.getShort(i), vertices.getShort(i + 2),
                    vertices.getShort(i + 4), vertices.getShort(i + 6)));
        }
        var triangles = new ArrayList<Face>(faceCount);
        for (int i = 0; i < faces.limit(); i += 4) {
            int a = u8(faces, i), b = u8(faces, i + 1), c = u8(faces, i + 2), slot = u8(faces, i + 3);
            require(a < vertexCount && b < vertexCount && c < vertexCount, "invalid sky face vertex index");
            require(gouraud || slot < textureCount, "invalid sky face texture slot");
            triangles.add(new Face(a, b, c, slot));
        }
        return new Cluster(sphere, positions, attributes(attrs, vertexCount, gouraud), triangles);
    }

    private static Attributes attributes(ByteBuffer bytes, int count, boolean gouraud) {
        if (gouraud) {
            var colors = new ArrayList<Rgba>(count);
            for (int i = 0; i < bytes.limit(); i += 4) {
                colors.add(new Rgba(u8(bytes, i), u8(bytes, i + 1), u8(bytes, i + 2), u8(bytes, i + 3)));
            }
            return new GouraudColors(colors);
        }
        var coordinates = new ArrayList<ST>(count);
        for (int i = 0; i < bytes.limit(); i += 4) {
            coordinates.add(new ST(u16(bytes, i), u16(bytes, i + 2)));
        }
        return new TextureCoordinates(coordinates);
    }

    /** Subsections may arrive in any physical order; only exact palette/pixel aliases share storage. */
    private ByteBuffer claim(int start, int length, String name) throws AssetFormatException {
        require(start >= HEADER_SIZE && fits(block, start, length), "invalid sky " + name + " span");
        if (length > 0) {
            int end = start + length;
            var before = occupied.floorEntry(start);
            var after = occupied.ceilingKey(start);
            require((before == null || before.getValue() <= start) && (after == null || end <= after),
                    "overlapping sky " + name + " span");
            occupied.put(start, end);
        }
        return slice(block, start, length);
    }

    /** The admitted overlays' rotation periods, from ReRAC ae1e343, sky_render_notes.md §6. */
    private static int rotationPeriod(Rac1ArtLevel level, int shell) {
        return switch (level) {
            case NOVALIS -> shell >= 2 && shell <= 4 ? 0x40000 >> (shell - 2) : 0;
            case KERWAN -> shell == 1 ? 0x10000 : shell == 2 ? 0x20000 : 0;
            case RILGAR_RACE_COURSE -> shell == 1 ? 50000 : 0;
            case ARIDIA -> 0;
        };
    }
}
