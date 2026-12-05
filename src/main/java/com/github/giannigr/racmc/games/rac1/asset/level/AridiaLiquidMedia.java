package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.*;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Verified class-854 controller and authored grid inputs, separate from gameplay. */
public final class AridiaLiquidMedia {
    static final int CLASS_ID = 854;
    // Independent NTSC r8718/r8720 and PAL r8728 bindings. The overlay hash pins the authored
    // ST, descriptors, colors and flags at each edition's own addresses.
    private static final Map<Rac1DiscRevision, Edition> EDITIONS = Map.of(
            Rac1DiscRevision.NTSC_U_V1_00, new Edition(
                    1_706_252, "3b33fa9cd040085110aaf9133788bd10d2b96f47c7ddeff8760d034e920f801f",
                    new Controller(0x2ea198, 0x2a4058, 0x24f748, 0x24fa80), 0x2a40d8, 0x2a48ac, 0x2a48b4,
                    0x1cb400, 0x1cb510, List.of(0x1f3c00, 0x1f3cd0, 0x1f3d30, 0x1f3d90, 0x1f3dd0, 0x1f3e10, 0x1f3c60)),
            Rac1DiscRevision.PAL_V2_00, new Edition(
                    1_711_452, "bf1262cde6e13a40482c14764124cd7a38b777711206148832d2e8562e9e0270",
                    new Controller(0x2eb5d0, 0x2a5238, 0x250720, 0x250a58), 0x2a52b8, 0x2a5a8c, 0x2a5a94,
                    0x1cb680, 0x1cb790, List.of(0x1f3ec0, 0x1f3f90, 0x1f3ff0, 0x1f4050, 0x1f4090, 0x1f40d0, 0x1f3f20)));

    // Both receipts agree on the ST multiplier, order bytes, group shapes and camera cuboids.
    private static final float ST_SCALE = Float.intBitsToFloat(0x3e2aaaab);
    private static final String ORDER_SHA256 =
            "9bcf6a8f160b7149694620e537e34a165f8e14ca20bc643e6a216a3e9bb5d750";
    private static final List<Integer> CUBOID_IDS = List.of(46, 48, 49);
    private static final List<String> CUBOID_SHA256 = List.of(
            "4c6783085983a241a5e8d85da100fa577ebad099c5a2aa6d06120b0996581757",
            "95a7cbb0b198ccbe030b15d49c5b65437add86956ca771cb0f79ccccc4db603e",
            "5af925bc79b088704cfc5e463f6de3e032d1abc817ca281fbc38f27b4e57a23a");
    private static final List<GridShape> GRIDS = List.of(
            new GridShape(0, 84, 70, 57), new GridShape(1, 42, 42, 31), new GridShape(1, 42, 35, 20),
            new GridShape(1, 21, 42, 17), new GridShape(1, 14, 7, 2), new GridShape(1, 7, 7, 1),
            new GridShape(2, 42, 28, 8));

    // NTSC r8722 and PAL r8728 agree on the bank census, timing in source ticks and local fog.
    private static final int FIRST_FRAME = 40, FRAME_COUNT = 64, TICKS_PER_FRAME = 30;
    private static final String FX_CENSUS = "b67e60059fa67fb152f9281946db48d7f934e56cb398c189be6f2fe1844da815";
    private static final Rac1LevelFog MUD_FOG = new Rac1LevelFog(0x0f0f19, 0, 260_080 / 1024f, 255, 0);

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
    private record Edition(int overlayBytes, String overlaySha256, Controller controller,
                           int initializeCall, int cullCall, int drawCall, int orderAddress, int stAddress,
                           List<Integer> recordAddresses) {}
    private record GridShape(int gate, int width, int height, int enabledBlocks) {}

    private AridiaLiquidMedia() {}

    static Intake read(Rac1LevelMedia source, Rac1MediaLease lease, ByteBuffer placements)
            throws AssetFormatException, IOException {
        require(source.profile().level() == Rac1ArtLevel.ARIDIA, "Unverified Aridia liquid level");
        var edition = requireEdition(lease.revision());
        var sections = verifiedSections(source.overlay(lease), edition);
        var controller = controller(sections, lease.revision());
        Optional<Mud> mud;
        try {
            var geometry = geometry(sections, edition, source.gameplay(), placements);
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

    static Controller decode(ByteBuffer overlay, Rac1DiscRevision revision) throws AssetFormatException {
        var edition = requireEdition(revision);
        return controller(verifiedSections(overlay, edition), revision);
    }

    static boolean matchesController(Rac1DiscRevision revision, Controller controller) {
        var edition = revision == null ? null : EDITIONS.get(revision);
        return edition != null && edition.controller().equals(controller);
    }

    private static Edition requireEdition(Rac1DiscRevision revision) throws AssetFormatException {
        var edition = revision == null ? null : EDITIONS.get(revision);
        require(edition != null, "Unverified Aridia liquid edition");
        return edition;
    }

    private static List<Rac1LevelWater.Section> verifiedSections(ByteBuffer overlay, Edition edition)
            throws AssetFormatException {
        require(overlay.remaining() == edition.overlayBytes() && edition.overlaySha256().equals(sha256(overlay)),
                "Unverified Aridia liquid overlay for this edition");
        var sections = Rac1LevelWater.overlay(overlay);
        require(sections.size() == 7, "Unexpected Aridia liquid overlay sections");
        return sections;
    }

    static Controller controller(List<Rac1LevelWater.Section> sections, Rac1DiscRevision revision)
            throws AssetFormatException {
        var edition = requireEdition(revision);
        var expected = edition.controller();
        verifyUpdateHandler(sections.get(3).data(), expected.update());
        var text = sections.get(6);
        verifyCall(text, edition.initializeCall(), expected.initializeTable());
        verifyCall(text, edition.cullCall(), expected.cullBlocks());
        verifyCall(text, edition.drawCall(), expected.drawBlocks());
        return expected;
    }

    private static Geometry geometry(List<Rac1LevelWater.Section> sections, Edition edition,
                                     ByteBuffer gameplay, ByteBuffer placements) throws AssetFormatException {
        var order = Rac1LevelWater.section(sections, edition.orderAddress(), Rac1LiquidGrid.ORDER_BYTES);
        require(sha256(order).equals(ORDER_SHA256), "Unverified Aridia mud vertex order");
        var st = scaledSt(Rac1LevelWater.section(sections, edition.stAddress(), Rac1LiquidGrid.ST_BYTES));
        var gates = cameraVolumes(gameplay, placements, CUBOID_SHA256);
        var groups = new ArrayList<Group>(GRIDS.size());
        for (int i = 0; i < GRIDS.size(); i++) {
            var shape = GRIDS.get(i);
            var desc = Rac1LevelWater.section(sections, edition.recordAddresses().get(i), 0x40);
            int width = u16(desc, 0x18), height = u16(desc, 0x1a);
            require(width == shape.width() && height == shape.height(), "Unverified Aridia mud grid dimensions");
            int blocks = width / Rac1LiquidGrid.BLOCK_CELLS * (height / Rac1LiquidGrid.BLOCK_CELLS);
            var colors = Rac1LevelWater.section(sections, desc.getInt(0x34), blocks * Rac1LiquidGrid.COLOR_BLOCK_BYTES);
            var flags = Rac1LevelWater.section(sections, desc.getInt(0x38), blocks);
            var grid = Rac1LiquidGrid.decode(desc.getFloat(0), desc.getFloat(4), desc.getFloat(8),
                    desc.getFloat(0x10), desc.getFloat(0x14), width, height, desc.getFloat(12), flags, colors, order, st);
            require(grid.blocks().size() == shape.enabledBlocks(), "Unverified Aridia mud block flags");
            groups.add(new Group(grid, gates.get(shape.gate())));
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

    static List<RilgarSeaMedia.CameraExclusion> cameraVolumes(ByteBuffer gameplay, ByteBuffer placements,
                                                              List<String> expectedDigests) throws AssetFormatException {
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
        require(ids.equals(CUBOID_IDS), "Unverified Aridia mud cuboid IDs");
        // Both Original liquid controllers reference the same authored transform format.
        // The Aridia predicate includes these volumes; Rilgar excludes them.
        var volumes = RilgarSeaMedia.cameraExclusions(gameplay, ids);
        int cuboids = gameplay.getInt(0x60);
        for (int i = 0; i < ids.size(); i++) {
            var box = slice(gameplay, cuboids + 16 + ids.get(i) * 128, 128);
            require(sha256(box).equals(expectedDigests.get(i)), "Unverified Aridia mud cuboid transform");
        }
        return volumes;
    }

    private static void verifyUpdateHandler(ByteBuffer table, int update) throws AssetFormatException {
        int matches = 0;
        for (int at = 0; fits(table, at, 12); at += 12) {
            int classId = table.getInt(at);
            if (classId == -1) {
                require(matches == 1, "Missing or duplicate Aridia liquid controller");
                return;
            }
            if (classId == CLASS_ID) {
                require(table.getInt(at + 4) == update, "Unverified Aridia liquid handler");
                matches++;
            }
        }
        throw new AssetFormatException("Missing Aridia liquid class-table terminator");
    }

    private static void verifyCall(Rac1LevelWater.Section text, int site, int expected) throws AssetFormatException {
        int offset = site - text.address();
        require(fits(text.data(), offset, 8), "Missing Aridia liquid call and delay slot");
        int word = text.data().getInt(offset);
        int target = ((site + 4) & 0xf0000000) | ((word & 0x03ffffff) << 2);
        require(word >>> 26 == 3 && target == expected, "Unverified Aridia liquid call");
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
