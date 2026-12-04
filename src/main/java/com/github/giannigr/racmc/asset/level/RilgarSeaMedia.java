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
import net.minecraft.world.phys.Vec3;

/** Class 879's NTSC L05 sea descriptor; independent of collision faces and class 831. */
public final class RilgarSeaMedia {
    static final int CLASS_ID = 879;
    // ReRAC ae1e343 (ISC), docs/plan/world_animation.md §3.3 and rc-formats/src/sea.rs.
    private static final int NTSC_STATE = 0x211b20;
    private static final int NTSC_ST_BLOCK = 0x1cb380;
    private static final int NTSC_UPDATE = 0x316110;

    /** Native FX frame references, before CLUT blending and upload. */
    public record Animation(int ticksPerFrame, List<TextureKey> frames) {
        public Animation { frames = List.copyOf(frames); }
    }

    public record Fog(float near, float far, float nearIntensity, float farIntensity, int rgb) {}

    public record Sea(Rac1LiquidGrid grid, Animation animation, Fog fog, List<Integer> cameraExclusionCuboids) {
        public Sea {
            cameraExclusionCuboids = List.copyOf(cameraExclusionCuboids);
        }

        public float initialHeight() { return grid.initialHeight(); }
        public float cullDistanceSquared() { return grid.cullDistanceSquared(); }
        public List<Rac1LiquidGrid.Block> blocks() { return grid.blocks(); }
    }

    /** Source-level camera exclusion, using the authored world-to-cuboid inverse. */
    public record CameraExclusion(int cuboid, Vec3 center, Vec3 invX, Vec3 invY, Vec3 invZ) {
        boolean contains(float x, float y, float z) {
            float dx = x - (float) center.x, dy = y - (float) center.y, dz = z - (float) center.z;
            return inside(dx * (float) invX.x + dy * (float) invY.x + dz * (float) invZ.x)
                    && inside(dx * (float) invX.y + dy * (float) invY.y + dz * (float) invZ.y)
                    && inside(dx * (float) invX.z + dy * (float) invY.z + dz * (float) invZ.z);
        }

        private static boolean inside(float coordinate) { return coordinate >= -1 && coordinate <= 1; }
    }

    /** Draw inputs only; enrollment still requires a verified material/depth policy. */
    public record Presentation(Sea sea, Rac1LiquidGridImage image, List<CameraExclusion> exclusions) {
        public Presentation { exclusions = List.copyOf(exclusions); }

        public boolean cameraAllows(float sourceX, float sourceY, float sourceZ) {
            return Float.isFinite(sourceX) && Float.isFinite(sourceY) && Float.isFinite(sourceZ)
                    && exclusions.stream().noneMatch(box -> box.contains(sourceX, sourceY, sourceZ));
        }

        /** Candidate strips after the class camera gate and common range test, before the native frustum check. */
        public List<Rac1LiquidGrid.Block> blocksInRange(float sourceX, float sourceY, float sourceZ, float height) {
            if (!cameraAllows(sourceX, sourceY, sourceZ)) return List.of();
            return sea.grid.blocksInRange(sourceX, sourceY, sourceZ, height);
        }
    }

    private RilgarSeaMedia() {}

    /** Candidate presentation intake only. This reader does not publish geometry or change water state. */
    public static Sea load(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        requireEdition(lease.revision());
        var source = Rac1LevelMedia.read(lease, Rac1ArtLevel.RILGAR_RACE_COURSE);
        var sea = read(source, lease);
        lease.checkValid();
        return sea;
    }

    public static Presentation loadPresentation(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        requireEdition(lease.revision());
        var source = Rac1LevelMedia.read(lease, Rac1ArtLevel.RILGAR_RACE_COURSE);
        return readPresentation(source, lease, Rac1MobyPlacement.table(source), new Rac1LevelTextures(source));
    }

    static Presentation readPresentation(Rac1LevelMedia source, Rac1MediaLease lease, ByteBuffer placements,
                                         Rac1LevelTextures textures) throws AssetFormatException, IOException {
        requireEdition(lease.revision());
        require(source.profile().level() == Rac1ArtLevel.RILGAR_RACE_COURSE, "Wrong level for Rilgar sea");
        var sea = decode(source.overlay(lease), exclusions(source.gameplay(), placements));
        var frames = new ArrayList<Rac1LiquidGridImage.Frame>(sea.animation.frames.size());
        for (var key : sea.animation.frames) {
            lease.checkValid();
            frames.add(textures.liquidGridFrame(key.id()));
        }
        var boxes = cameraExclusions(source.gameplay(), sea.cameraExclusionCuboids);
        var image = new Rac1LiquidGridImage(sea.animation.ticksPerFrame, frames);
        lease.checkValid();
        return new Presentation(sea, image, boxes);
    }

    static void requireEdition(Rac1DiscRevision revision) throws AssetFormatException {
        require(revision == Rac1DiscRevision.NTSC_U_V1_00, "Unverified Rilgar sea edition");
    }

    private static Sea read(Rac1LevelMedia source, Rac1MediaLease lease) throws AssetFormatException, IOException {
        var exclusions = exclusions(source.gameplay(), Rac1MobyPlacement.table(source));
        return decode(source.overlay(lease), exclusions);
    }

    static List<CameraExclusion> cameraExclusions(ByteBuffer gameplay, List<Integer> ids) throws AssetFormatException {
        int table = cuboidTable(gameplay);
        int count = gameplay.getInt(table);
        var result = new ArrayList<CameraExclusion>(ids.size());
        for (int id : ids) {
            require(id >= 0 && id < count, "Invalid Rilgar sea camera exclusion");
            var box = slice(gameplay, table + 16 + id * 128, 128);
            var inverse = List.of(vector(box, 0x40), vector(box, 0x50), vector(box, 0x60));
            for (int i = 0; i < 3; i++) {
                var axis = vector(box, i * 16);
                var local = inverse.get(0).scale(axis.x).add(inverse.get(1).scale(axis.y)).add(inverse.get(2).scale(axis.z));
                require(Math.abs(local.x - (i == 0 ? 1 : 0)) <= .002
                        && Math.abs(local.y - (i == 1 ? 1 : 0)) <= .002
                        && Math.abs(local.z - (i == 2 ? 1 : 0)) <= .002, "Invalid Rilgar sea cuboid inverse");
            }
            result.add(new CameraExclusion(id, vector(box, 0x30), inverse.get(0), inverse.get(1), inverse.get(2)));
        }
        return List.copyOf(result);
    }

    private static Vec3 vector(ByteBuffer bytes, int at) throws AssetFormatException {
        return new Vec3(finite(bytes, at), finite(bytes, at + 4), finite(bytes, at + 8));
    }

    static Sea decode(ByteBuffer bytes, List<Integer> exclusions) throws AssetFormatException {
        var overlay = Rac1LevelWater.overlay(bytes);
        verifyController(overlay);
        var state = Rac1LevelWater.section(overlay, NTSC_STATE, 0x40);
        float x = finite(state, 0), y = finite(state, 4), z = finite(state, 8);
        float distanceSquared = finite(state, 0xc);
        float dx = finite(state, 0x10), dy = finite(state, 0x14);
        int width = u16(state, 0x18), height = u16(state, 0x1a);
        int first = u16(state, 0x3c), count = u8(state, 0x3e), period = u8(state, 0x33);
        require(width == 42 && height == 35 && dx == 30 && dy == 30 && distanceSquared > 0
                && first == 43 && count == 16 && period == 15, "Unverified NTSC Rilgar sea state");
        var fog = new Fog(finite(state, 0x20), finite(state, 0x24), finite(state, 0x28), finite(state, 0x2c),
                u8(state, 0x30) << 16 | u8(state, 0x31) << 8 | u8(state, 0x32));
        require(fog.near >= 0 && fog.far > fog.near && fog.nearIntensity >= 0 && fog.nearIntensity <= 255
                && fog.farIntensity >= 0 && fog.farIntensity <= 255, "Invalid Rilgar sea fog");
        var frames = new ArrayList<TextureKey>(count);
        for (int id = first; id < first + count; id++) frames.add(new TextureKey(TextureTable.FX, id));

        int blockCount = (width / Rac1LiquidGrid.BLOCK_CELLS) * (height / Rac1LiquidGrid.BLOCK_CELLS);
        var flags = Rac1LevelWater.section(overlay, state.getInt(0x38), blockCount);
        var colors = Rac1LevelWater.section(overlay, state.getInt(0x34), blockCount * Rac1LiquidGrid.COLOR_BLOCK_BYTES);
        var indices = Rac1LevelWater.section(overlay, NTSC_ST_BLOCK - 0x100, Rac1LiquidGrid.ORDER_BYTES);
        var st = Rac1LevelWater.section(overlay, NTSC_ST_BLOCK + 0x10, Rac1LiquidGrid.ST_BYTES);
        // The NTSC class passes 1.0 to its ST initializer.
        var grid = Rac1LiquidGrid.decode(x, y, z, dx, dy, width, height, distanceSquared, flags, colors, indices, st);
        require(!grid.blocks().isEmpty(), "Missing enabled Rilgar sea blocks");
        return new Sea(grid, new Animation(period, frames), fog, exclusions);
    }

    /** Class identity and EE calls retained in r8690/r8706. These do not identify a consumed GS packet. */
    private static void verifyController(List<Rac1LevelWater.Section> overlay) throws AssetFormatException {
        require(overlay.size() == 7, "Unexpected Rilgar sea overlay sections");
        var table = overlay.get(3).data();
        int at = 0, matches = 0;
        while (fits(table, at, 12) && table.getInt(at) != -1) {
            if (table.getInt(at) == CLASS_ID) {
                require(table.getInt(at + 4) == NTSC_UPDATE, "Unverified NTSC Rilgar sea handler");
                matches++;
            }
            at += 12;
        }
        require(fits(table, at, 12) && matches == 1, "Missing or duplicate NTSC Rilgar sea controller");
        var text = overlay.get(6);
        requireCall(text, 0x316148, 0x2ce110);
        requireCall(text, 0x3160e4, 0x2ce830);
        requireCall(text, 0x2ce83c, 0x2ce130);
        requireCall(text, 0x2ce85c, 0x2775c8);
        requireCall(text, 0x2ce864, 0x277900);
        requireCall(text, 0x2ce86c, 0x2ce720);
    }

    private static void requireCall(Rac1LevelWater.Section text, int site, int target) throws AssetFormatException {
        int offset = site - text.address();
        require(fits(text.data(), offset, 8) && fits(text.data(), target - text.address(), 4),
                "Missing NTSC Rilgar sea code range");
        int instruction = text.data().getInt(offset);
        require(instruction >>> 26 == 3 && (instruction & 0x03ffffff) << 2 == target,
                "Unverified NTSC Rilgar sea call");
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
        int count = gameplay.getInt(cuboidTable(gameplay));
        var result = new ArrayList<Integer>(8);
        for (int i = 0; i < 8; i++) {
            int cuboid = pvar.getInt(i * Integer.BYTES);
            require(cuboid >= -1 && cuboid < count, "Invalid Rilgar sea camera exclusion");
            if (cuboid >= 0) result.add(cuboid);
        }
        return List.copyOf(result);
    }

    private static int cuboidTable(ByteBuffer gameplay) throws AssetFormatException {
        require(fits(gameplay, 0x60, 4), "Missing L05 cuboid pointer");
        int table = gameplay.getInt(0x60);
        require(table > 0 && fits(gameplay, table, 16), "Missing Rilgar sea cuboid table");
        int count = gameplay.getInt(table);
        require(count >= 0 && fits(gameplay, table + 16L, count * 128L), "Invalid Rilgar sea cuboid table");
        return table;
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
