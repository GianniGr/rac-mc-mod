package com.github.giannigr.racmc.asset.level;

import static com.github.giannigr.racmc.asset.level.Rac1LevelBytes.*;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.TextureKey;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.TextureTable;
import com.github.giannigr.racmc.disc.DiscFormatException;
import com.github.giannigr.racmc.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import com.github.giannigr.racmc.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Class 879's NTSC L05 sea descriptor; independent of collision faces and class 831. */
public final class RilgarSeaMedia {
    static final int CLASS_ID = 879;
    // ReRAC ae1e343 (ISC), docs/plan/world_animation.md §3.3 and rc-formats/src/sea.rs.
    private static final int NTSC_STATE = 0x211b20;
    private static final int NTSC_ST_BLOCK = 0x1cb380;
    private static final int BLOCK_CELLS = 7;
    private static final int BLOCK_POINTS = BLOCK_CELLS + 1;
    private static final int STRIP_VERTICES = 124;
    private static final int COLOR_BLOCK_BYTES = 0x200;

    public record Vertex(float x, float y, float s, float t, int gsRgba) {}

    public record Block(int id, List<Vertex> strip) {
        public Block { strip = List.copyOf(strip); }
    }

    /** Native FX frame references, before CLUT blending and upload. */
    public record Animation(int ticksPerFrame, List<TextureKey> frames) {
        public Animation { frames = List.copyOf(frames); }
    }

    public record Fog(float near, float far, float nearIntensity, float farIntensity, int rgb) {}

    public record Sea(float initialHeight, float cullDistanceSquared, List<Block> blocks,
                      Animation animation, Fog fog, List<Integer> cameraExclusionCuboids) {
        public Sea {
            blocks = List.copyOf(blocks);
            cameraExclusionCuboids = List.copyOf(cameraExclusionCuboids);
        }
    }

    private RilgarSeaMedia() {}

    /** Candidate presentation intake only. This reader does not publish geometry or change water state. */
    public static Sea load(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        require(lease.revision() == Rac1DiscRevision.NTSC_U_V1_00, "Unverified Rilgar sea edition");
        var source = Rac1LevelMedia.read(lease, Rac1ArtLevel.RILGAR_RACE_COURSE);
        var exclusions = exclusions(source.gameplay(), Rac1MobyPlacement.table(source));
        var sea = decode(source.overlay(lease), exclusions);
        lease.checkValid();
        return sea;
    }

    static Sea decode(ByteBuffer bytes, List<Integer> exclusions) throws AssetFormatException {
        var overlay = Rac1LevelWater.overlay(bytes);
        var state = Rac1LevelWater.section(overlay, NTSC_STATE, 0x40);
        float x = finite(state, 0), y = finite(state, 4), z = finite(state, 8);
        float distanceSquared = finite(state, 0xc);
        float dx = finite(state, 0x10), dy = finite(state, 0x14);
        int width = u16(state, 0x18), height = u16(state, 0x1a);
        int first = u16(state, 0x3c), count = u8(state, 0x3e), period = u8(state, 0x33);
        require(width == 42 && height == 35 && dx == 30 && dy == 30 && distanceSquared > 0
                && first == 43 && count == 16 && period == 15, "Unverified NTSC Rilgar sea state");
        float farX = x + width * dx, farY = y + height * dy;
        require(farX > x && farY > y && Float.isFinite(farX) && Float.isFinite(farY),
                "Invalid Rilgar sea extent");
        var fog = new Fog(finite(state, 0x20), finite(state, 0x24), finite(state, 0x28), finite(state, 0x2c),
                u8(state, 0x30) << 16 | u8(state, 0x31) << 8 | u8(state, 0x32));
        require(fog.near >= 0 && fog.far > fog.near && fog.nearIntensity >= 0 && fog.nearIntensity <= 255
                && fog.farIntensity >= 0 && fog.farIntensity <= 255, "Invalid Rilgar sea fog");
        var frames = new ArrayList<TextureKey>(count);
        for (int id = first; id < first + count; id++) frames.add(new TextureKey(TextureTable.FX, id));

        int columns = width / BLOCK_CELLS;
        int blockCount = columns * (height / BLOCK_CELLS);
        var flags = Rac1LevelWater.section(overlay, state.getInt(0x38), blockCount);
        var colors = Rac1LevelWater.section(overlay, state.getInt(0x34), blockCount * COLOR_BLOCK_BYTES);
        var indices = Rac1LevelWater.section(overlay, NTSC_ST_BLOCK - 0x100, STRIP_VERTICES * Short.BYTES);
        var st = Rac1LevelWater.section(overlay, NTSC_ST_BLOCK + 0x10, STRIP_VERTICES * 2 * Float.BYTES);
        var local = new ArrayList<Vertex>(STRIP_VERTICES);
        for (int i = 0; i < STRIP_VERTICES; i++) {
            int offset = indices.getShort(i * Short.BYTES);
            require(offset >= 0 && offset % 8 == 0 && offset / 8 < BLOCK_POINTS * BLOCK_POINTS,
                    "Invalid Rilgar sea strip point");
            int point = offset / 8;
            local.add(new Vertex((point % BLOCK_POINTS) * dx, (point / BLOCK_POINTS) * dy,
                    finite(st, i * 8), finite(st, i * 8 + 4), 0));
        }
        var blocks = new ArrayList<Block>(blockCount);
        for (int id = 0; id < blockCount; id++) {
            if (flags.get(id) == 0) continue;
            float left = x + (id % columns) * BLOCK_CELLS * dx;
            float top = y + (id / columns) * BLOCK_CELLS * dy;
            var strip = new ArrayList<Vertex>(STRIP_VERTICES);
            for (int i = 0; i < STRIP_VERTICES; i++) {
                var vertex = local.get(i);
                strip.add(new Vertex(left + vertex.x, top + vertex.y, vertex.s, vertex.t,
                        colors.getInt(id * COLOR_BLOCK_BYTES + 0x10 + i * Integer.BYTES)));
            }
            blocks.add(new Block(id, strip));
        }
        require(!blocks.isEmpty(), "Missing enabled Rilgar sea blocks");
        return new Sea(z, distanceSquared, blocks, new Animation(period, frames), fog, exclusions);
    }

    static List<Integer> exclusions(ByteBuffer gameplay, ByteBuffer placements) throws AssetFormatException {
        int row = -1;
        for (int at = 0; at < placements.limit(); at += Rac1LevelMobys.STRIDE) {
            if (placements.getInt(at + 0x18) != CLASS_ID) continue;
            require(row < 0, "Duplicate Rilgar sea controller");
            row = at;
        }
        require(row >= 0, "Missing Rilgar sea controller");
        var pvar = controllerParameters(gameplay, placements.getInt(row + 0x58));
        int table = gameplay.getInt(0x60);
        require(table > 0 && fits(gameplay, table, 16), "Missing Rilgar sea cuboid table");
        int count = gameplay.getInt(table);
        require(count >= 0 && fits(gameplay, table + 16L, count * 128L), "Invalid Rilgar sea cuboid table");
        var result = new ArrayList<Integer>(8);
        for (int i = 0; i < 8; i++) {
            int cuboid = pvar.getInt(i * Integer.BYTES);
            require(cuboid >= -1 && cuboid < count, "Invalid Rilgar sea camera exclusion");
            if (cuboid >= 0) result.add(cuboid);
        }
        return List.copyOf(result);
    }

    private static ByteBuffer controllerParameters(ByteBuffer gameplay, int index) throws AssetFormatException {
        require(fits(gameplay, 0, 36 * Integer.BYTES), "Missing L05 gameplay header");
        int table = gameplay.getInt(0x54), data = gameplay.getInt(0x58);
        int end = gameplay.limit();
        for (int field = 0; field < 36 * Integer.BYTES; field += Integer.BYTES) {
            int section = gameplay.getInt(field);
            if (section > data) end = Math.min(end, section);
        }
        long entry = table + 8L * index;
        require(table > 0 && data < end && index >= 0 && entry + 8 <= data,
                "Invalid Rilgar sea parameter index");
        int offset = gameplay.getInt((int) entry), length = gameplay.getInt((int) entry + 4);
        long start = (long) data + offset;
        require(offset >= 0 && length >= 8 * Integer.BYTES && start + length <= end,
                "Invalid Rilgar sea parameter extent");
        return slice(gameplay, (int) start, 8 * Integer.BYTES);
    }

    private static float finite(ByteBuffer data, int at) throws AssetFormatException {
        float value = data.getFloat(at);
        require(Float.isFinite(value), "Non-finite Rilgar sea field");
        return value;
    }
}
