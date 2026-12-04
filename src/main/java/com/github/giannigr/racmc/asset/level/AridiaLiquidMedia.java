package com.github.giannigr.racmc.asset.level;

import static com.github.giannigr.racmc.asset.level.Rac1LevelBytes.*;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/** Verified NTSC class-854 controller and authored grid inputs, separate from gameplay. */
public final class AridiaLiquidMedia {
    static final int CLASS_ID = 854;
    private static final int OVERLAY_BYTES = 1_706_252;
    private static final String OVERLAY_SHA256 =
            "3b33fa9cd040085110aaf9133788bd10d2b96f47c7ddeff8760d034e920f801f";
    private static final int UPDATE = 0x2ea198;
    // Closed NTSC L02 r8718/r8720: authored order upload, initialized ST source,
    // and record operands in exact draw order. The ST output itself is writable.
    private static final int ORDER = 0x1cb400, ST_SOURCE = 0x1cb510;
    private static final float ST_SCALE = Float.intBitsToFloat(0x3e2aaaab);
    private static final String ORDER_SHA256 =
            "9bcf6a8f160b7149694620e537e34a165f8e14ca20bc643e6a216a3e9bb5d750";
    // Closed NTSC L02 r8722: setup uses FX 40–103 at 30 source ticks, and every frame shares a palette.
    private static final int FIRST_FRAME = 40, FRAME_COUNT = 64, TICKS_PER_FRAME = 30;
    private static final String FX_CENSUS = "b67e60059fa67fb152f9281946db48d7f934e56cb398c189be6f2fe1844da815";
    private static final Rac1LevelFog MUD_FOG = new Rac1LevelFog(0x0f0f19, 0, 260_080 / 1024f, 255, 0);
    private static final List<Record> RECORDS = List.of(
            new Record(0x1f3c00, 0, 84, 70, 57), new Record(0x1f3cd0, 1, 42, 42, 31),
            new Record(0x1f3d30, 1, 42, 35, 20), new Record(0x1f3d90, 1, 21, 42, 17),
            new Record(0x1f3dd0, 1, 14, 7, 2), new Record(0x1f3e10, 1, 7, 7, 1),
            new Record(0x1f3c60, 2, 42, 28, 8));

    /** Original EE virtual addresses, not offsets into the art buffers. */
    public record Controller(int update, int initializeTable, int cullBlocks, int drawBlocks) {}

    /** A class-854 camera cuboid admits this group only when it contains the source-space eye. */
    public record Group(Rac1LiquidGrid grid, RilgarSeaMedia.CameraExclusion cameraVolume) {
        public boolean cameraAllows(float x, float y, float z) {
            return cameraVolume.contains(x, y, z);
        }
    }

    /** Geometry only. A compatible source animation is required before renderer enrollment. */
    public record Geometry(List<Group> groups) {
        public Geometry { groups = List.copyOf(groups); }
    }

    /** The grid can be retained as metadata if its exact source animation fails validation. */
    public record Mud(Geometry geometry, Optional<Rac1LiquidGridImage> image) {
        public Rac1LevelFog fog() { return MUD_FOG; }
    }

    record Intake(Controller controller, Optional<Mud> mud) {}
    private record Record(int address, int gate, int width, int height, int enabledBlocks) {}

    private AridiaLiquidMedia() {}

    static Intake read(Rac1LevelMedia source, Rac1MediaLease lease, ByteBuffer placements)
            throws AssetFormatException, IOException {
        require(source.profile().level() == Rac1ArtLevel.ARIDIA
                && lease.revision() == Rac1DiscRevision.NTSC_U_V1_00, "Unverified Aridia liquid edition or level");
        var sections = verifiedSections(source.overlay(lease));
        var controller = controller(sections);
        Optional<Mud> mud;
        try {
            var geometry = geometry(sections, source.gameplay(), placements);
            mud = Optional.of(new Mud(geometry, image(source)));
        } catch (AssetFormatException incompatible) {
            LogUtils.getLogger().debug("Original Aridia mud grid data is unavailable", incompatible);
            mud = Optional.empty();
        }
        lease.checkValid();
        return new Intake(controller, mud);
    }

    private static Optional<Rac1LiquidGridImage> image(Rac1LevelMedia source) {
        try {
            return Optional.of(Rac1LevelTextures.verifiedSharedPaletteAnimation(source.index(), source.coreIndex(),
                    source.coreBytes(), FIRST_FRAME, FRAME_COUNT, TICKS_PER_FRAME, FX_CENSUS));
        } catch (AssetFormatException incompatible) {
            LogUtils.getLogger().debug("Original Aridia mud animation is unavailable", incompatible);
            return Optional.empty();
        }
    }

    static Controller decode(ByteBuffer overlay) throws AssetFormatException {
        return controller(verifiedSections(overlay));
    }

    private static List<Rac1LevelWater.Section> verifiedSections(ByteBuffer overlay) throws AssetFormatException {
        require(overlay.remaining() == OVERLAY_BYTES && OVERLAY_SHA256.equals(sha256(overlay)),
                "Unverified NTSC Aridia liquid overlay");
        var sections = Rac1LevelWater.overlay(overlay);
        require(sections.size() == 7, "Unexpected Aridia liquid overlay sections");
        return sections;
    }

    private static Controller controller(List<Rac1LevelWater.Section> sections) throws AssetFormatException {
        int update = updateHandler(sections.get(3).data());
        var text = sections.get(6);
        return new Controller(update, callTarget(text, 0x2a40d8, 0x2a4058),
                callTarget(text, 0x2a48ac, 0x24f748), callTarget(text, 0x2a48b4, 0x24fa80));
    }

    private static Geometry geometry(List<Rac1LevelWater.Section> sections, ByteBuffer gameplay, ByteBuffer placements)
            throws AssetFormatException {
        var order = Rac1LevelWater.section(sections, ORDER, Rac1LiquidGrid.ORDER_BYTES);
        require(sha256(order).equals(ORDER_SHA256), "Unverified Aridia mud vertex order");
        var st = scaledSt(Rac1LevelWater.section(sections, ST_SOURCE, Rac1LiquidGrid.ST_BYTES));
        var gates = cameraVolumes(gameplay, placements);
        var groups = new ArrayList<Group>(RECORDS.size());
        for (var record : RECORDS) {
            var desc = Rac1LevelWater.section(sections, record.address(), 0x40);
            int width = u16(desc, 0x18), height = u16(desc, 0x1a);
            require(width == record.width() && height == record.height(), "Unverified Aridia mud grid dimensions");
            int blocks = width / Rac1LiquidGrid.BLOCK_CELLS * (height / Rac1LiquidGrid.BLOCK_CELLS);
            var colors = Rac1LevelWater.section(sections, desc.getInt(0x34), blocks * Rac1LiquidGrid.COLOR_BLOCK_BYTES);
            var flags = Rac1LevelWater.section(sections, desc.getInt(0x38), blocks);
            var grid = Rac1LiquidGrid.decode(desc.getFloat(0), desc.getFloat(4), desc.getFloat(8),
                    desc.getFloat(0x10), desc.getFloat(0x14), width, height, desc.getFloat(12), flags, colors, order, st);
            require(grid.blocks().size() == record.enabledBlocks(), "Unverified Aridia mud block flags");
            groups.add(new Group(grid, gates.get(record.gate())));
        }
        return new Geometry(groups);
    }

    static ByteBuffer scaledSt(ByteBuffer source) throws AssetFormatException {
        require(source.remaining() == Rac1LiquidGrid.ST_BYTES, "Invalid Aridia mud ST source extent");
        var result = view(new byte[Rac1LiquidGrid.ST_BYTES]);
        for (int at = 0; at < result.limit(); at += Float.BYTES) {
            float value = source.getFloat(source.position() + at) * ST_SCALE;
            require(Float.isFinite(value), "Nonfinite Aridia mud ST");
            result.putFloat(at, value);
        }
        return result;
    }

    static List<RilgarSeaMedia.CameraExclusion> cameraVolumes(ByteBuffer gameplay, ByteBuffer placements)
            throws AssetFormatException {
        int stride = Rac1LevelMobys.STRIDE;
        require(fits(gameplay, 0, 36L * Integer.BYTES)
                && Rac1MobyPlacement.classId(placements, 713) == CLASS_ID, "Missing Aridia mud controller");
        int index = placements.getInt(713 * stride + 0x58);
        int table = gameplay.getInt(0x54), data = gameplay.getInt(0x58), end = gameplay.limit();
        long entry = table + (long) index * 8;
        require(index == 655 && table > 0 && data > table && entry + 8 <= data && fits(gameplay, entry, 8),
                "Unverified Aridia mud pvar row");
        for (int at = 0; at < 36 * Integer.BYTES; at += Integer.BYTES) {
            int next = gameplay.getInt(at);
            if (next > data) end = Math.min(end, next);
        }
        int offset = gameplay.getInt((int) entry), length = gameplay.getInt((int) entry + 4);
        long start = (long) data + offset;
        require(offset >= 0 && length >= 12 && start + length <= end, "Invalid Aridia mud pvar extent");
        var gates = slice(gameplay, (int) start, 12);
        var ids = List.of(gates.getInt(0), gates.getInt(4), gates.getInt(8));
        require(ids.equals(List.of(46, 48, 49)), "Unverified Aridia mud cuboid IDs");
        // Both Original liquid controllers reference the same authored transform format.
        // The Aridia predicate includes these volumes; Rilgar excludes them.
        return RilgarSeaMedia.cameraExclusions(gameplay, ids);
    }

    private static int updateHandler(ByteBuffer table) throws AssetFormatException {
        int matches = 0;
        for (int at = 0; fits(table, at, 12); at += 12) {
            int classId = table.getInt(at);
            if (classId == -1) {
                require(matches == 1, "Missing or duplicate Aridia liquid controller");
                return UPDATE;
            }
            if (classId == CLASS_ID) {
                require(table.getInt(at + 4) == UPDATE, "Unverified Aridia liquid handler");
                matches++;
            }
        }
        throw new AssetFormatException("Missing Aridia liquid class-table terminator");
    }

    private static int callTarget(Rac1LevelWater.Section text, int site, int expected) throws AssetFormatException {
        int offset = site - text.address();
        require(fits(text.data(), offset, 8), "Missing Aridia liquid call and delay slot");
        int word = text.data().getInt(offset);
        int target = ((site + 4) & 0xf0000000) | ((word & 0x03ffffff) << 2);
        require(word >>> 26 == 3 && target == expected, "Unverified Aridia liquid call");
        return target;
    }

    private static String sha256(ByteBuffer bytes) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(bytes.duplicate());
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }
}
