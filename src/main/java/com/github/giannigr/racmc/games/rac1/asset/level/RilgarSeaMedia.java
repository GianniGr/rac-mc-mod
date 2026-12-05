package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.*;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.TextureKey;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.TextureTable;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Class 879's authored L05 sea inputs; independent of collision faces and class 831. */
public final class RilgarSeaMedia {
    static final int CLASS_ID = 879;
    record Call(int site, int target) {}
    record Feed(int order, int st, String orderSha256, String stSha256, String flagsSha256) {}
    record Identity(int overlayBytes, String overlaySha256, int tableAddress, int classRow,
                    String tableSha256, String cameraSha256, String framesSha256) {}
    record Edition(int descriptor, int update, List<Call> calls, Identity identity, Feed feed) {}

    // ReRAC ae1e343 §3.3 and sea.rs; NTSC operands confirmed in r8690/r8706.
    private static final Edition NTSC = new Edition(0x211b20, 0x316110, List.of(
            new Call(0x316148, 0x2ce110), new Call(0x3160e4, 0x2ce830), new Call(0x2ce83c, 0x2ce130),
            new Call(0x2ce85c, 0x2775c8), new Call(0x2ce864, 0x277900), new Call(0x2ce86c, 0x2ce720)),
            null, new Feed(0x1cb280, 0x1cb390, null, null, null));
    // PAL r8730 binds controller, descriptor, cuboids and stored FX; r8732 binds order,
    // unit-scale ST, and all 30 enabled blocks. The writable ST destination is not an art input.
    private static final Edition PAL = new Edition(0x211e60, 0x3175d8, List.of(
            new Call(0x317708, 0x228490), new Call(0x31758c, 0x28acd8), new Call(0x3175ac, 0x2cfa68),
            new Call(0x2cfa8c, 0x22dde8)),
            new Identity(1_905_144, "a726f66e8dc12cb0138b049b7a6edc8a93f176cd2132f067c24775009ccdcaec",
                    0x219000, 0x219510, "31407c21a202edfa4ffcf204045f05ef5b8b8b982137def907e784e4c6136475",
                    "c6030da5a773bd27f32d2e854f185880a357a13aedac44d0a0d6598279f35378",
                    "392c7c4fa0b0e66a21b0dcfe4c04d91dd78cc2692c784c5d951852112466262c"),
            new Feed(0x1cb580, 0x1cb690,
                    "9bcf6a8f160b7149694620e537e34a165f8e14ca20bc643e6a216a3e9bb5d750",
                    "5e9594dae50065df4174d7df246df4aaf3fc50b3150f1360bd38ca8a90b5b065",
                    "5cc7f71eb464de4bb7ad9c0356a7fe564e4e9ea0df09364c54f495d0dc2c12e6"));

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

    /** Verified source art inputs. The client owns the display material and render pass. */
    public record Presentation(Sea sea, Rac1LiquidGridImage image, List<CameraExclusion> exclusions,
                               Rac1DiscRevision revision) {
        public Presentation(Sea sea, Rac1LiquidGridImage image, List<CameraExclusion> exclusions) {
            this(sea, image, exclusions, Rac1DiscRevision.NTSC_U_V1_00);
        }

        public Presentation { exclusions = List.copyOf(exclusions); }

        public boolean cameraAllows(float sourceX, float sourceY, float sourceZ) {
            return Float.isFinite(sourceX) && Float.isFinite(sourceY) && Float.isFinite(sourceZ)
                    && exclusions.stream().noneMatch(box -> box.contains(sourceX, sourceY, sourceZ));
        }
    }

    private RilgarSeaMedia() {}

    /** Candidate presentation intake only. This reader does not publish geometry or change water state. */
    public static Sea load(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        var edition = requireEdition(lease.revision());
        var source = Rac1LevelMedia.read(lease, Rac1ArtLevel.RILGAR_RACE_COURSE);
        var sea = read(source, lease, Rac1MobyPlacement.table(source), edition);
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
        var edition = requireEdition(lease.revision());
        require(source.profile().level() == Rac1ArtLevel.RILGAR_RACE_COURSE, "Wrong level for Rilgar sea");
        var sea = read(source, lease, placements, edition);
        var frames = new ArrayList<Rac1LiquidGridImage.Frame>(sea.animation.frames.size());
        for (var key : sea.animation.frames) {
            lease.checkValid();
            frames.add(textures.liquidGridFrame(key.id()));
        }
        if (edition.identity != null) verifyStoredFrames(frames, edition.identity.framesSha256);
        var boxes = cameraExclusions(source.gameplay(), sea.cameraExclusionCuboids);
        var image = new Rac1LiquidGridImage(sea.animation.ticksPerFrame, frames);
        lease.checkValid();
        return new Presentation(sea, image, boxes, lease.revision());
    }

    static boolean supports(Rac1DiscRevision revision) {
        return edition(revision) != null;
    }

    static Edition requireEdition(Rac1DiscRevision revision) throws AssetFormatException {
        var edition = edition(revision);
        require(edition != null, "Unverified Rilgar sea edition");
        return edition;
    }

    private static Edition edition(Rac1DiscRevision revision) {
        if (revision == Rac1DiscRevision.NTSC_U_V1_00) return NTSC;
        if (revision == Rac1DiscRevision.PAL_V2_00) return PAL;
        return null;
    }

    private static Sea read(Rac1LevelMedia source, Rac1MediaLease lease, ByteBuffer placements, Edition edition)
            throws AssetFormatException, IOException {
        var gameplay = source.gameplay();
        var ids = exclusions(gameplay, placements);
        if (edition.identity != null) {
            require(ids.equals(List.of(11, 12, 27)), "Unverified Rilgar sea camera exclusions");
            verifyCuboids(gameplay, ids, edition.identity.cameraSha256);
        }
        return decode(source.overlay(lease), ids, edition);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String sha(ByteBuffer data) {
        var digest = sha256();
        digest.update(data.duplicate());
        return hex(digest.digest());
    }

    private static String hex(byte[] digest) {
        return HexFormat.of().formatHex(digest);
    }

    static void verifyCuboids(ByteBuffer gameplay, List<Integer> ids, String expected) throws AssetFormatException {
        int table = cuboidTable(gameplay);
        int count = gameplay.getInt(table);
        var digest = sha256();
        for (int id : ids) {
            require(id >= 0 && id < count, "Invalid Rilgar sea camera exclusion");
            digest.update(slice(gameplay, table + 16 + id * 128, 128));
        }
        require(hex(digest.digest()).equals(expected), "Unverified Rilgar sea camera cuboids");
    }

    static void verifyStoredFrames(List<Rac1LiquidGridImage.Frame> frames, String expected) throws AssetFormatException {
        var frameDigest = sha256();
        var census = sha256();
        for (var frame : frames) {
            frame.updateStoredDigest(frameDigest);
            census.update(frameDigest.digest());
        }
        require(hex(census.digest()).equals(expected), "Unverified Rilgar sea FX frames or palettes");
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
        return decode(bytes, exclusions, NTSC);
    }

    static Sea decode(ByteBuffer bytes, List<Integer> exclusions, Edition edition) throws AssetFormatException {
        var identity = edition.identity;
        if (identity != null) {
            require(bytes.remaining() == identity.overlayBytes && sha(bytes).equals(identity.overlaySha256),
                    "Unverified Rilgar sea overlay for this edition");
        }
        var overlay = Rac1LevelWater.overlay(bytes);
        verifyController(overlay, edition);
        var state = Rac1LevelWater.section(overlay, edition.descriptor, 0x40);
        float x = finite(state, 0), y = finite(state, 4), z = finite(state, 8);
        float distanceSquared = finite(state, 0xc);
        float dx = finite(state, 0x10), dy = finite(state, 0x14);
        int width = u16(state, 0x18), height = u16(state, 0x1a);
        int first = u16(state, 0x3c), count = u8(state, 0x3e), period = u8(state, 0x33);
        require(width == 42 && height == 35 && dx == 30 && dy == 30 && distanceSquared > 0
                && first == 43 && count == 16 && period == 15, "Unverified Rilgar sea state");
        var fog = new Fog(finite(state, 0x20), finite(state, 0x24), finite(state, 0x28), finite(state, 0x2c),
                u8(state, 0x30) << 16 | u8(state, 0x31) << 8 | u8(state, 0x32));
        require(fog.near >= 0 && fog.far > fog.near && fog.nearIntensity >= 0 && fog.nearIntensity <= 255
                && fog.farIntensity >= 0 && fog.farIntensity <= 255, "Invalid Rilgar sea fog");
        var frames = new ArrayList<TextureKey>(count);
        for (int id = first; id < first + count; id++) frames.add(new TextureKey(TextureTable.FX, id));

        int blockCount = (width / Rac1LiquidGrid.BLOCK_CELLS) * (height / Rac1LiquidGrid.BLOCK_CELLS);
        var flags = Rac1LevelWater.section(overlay, state.getInt(0x38), blockCount);
        var colors = Rac1LevelWater.section(overlay, state.getInt(0x34), blockCount * Rac1LiquidGrid.COLOR_BLOCK_BYTES);
        var feed = edition.feed;
        var indices = Rac1LevelWater.section(overlay, feed.order, Rac1LiquidGrid.ORDER_BYTES);
        var st = Rac1LevelWater.section(overlay, feed.st, Rac1LiquidGrid.ST_BYTES);
        if (identity != null) {
            require(sha(indices).equals(feed.orderSha256) && sha(st).equals(feed.stSha256)
                    && sha(flags).equals(feed.flagsSha256), "Unverified Rilgar sea order, ST or block flags");
        }
        // The verified NTSC and PAL initializers both use unit scale.
        var grid = Rac1LiquidGrid.decode(x, y, z, dx, dy, width, height, distanceSquared, flags, colors, indices, st);
        require(!grid.blocks().isEmpty(), "Missing enabled Rilgar sea blocks");
        if (identity != null) require(grid.blocks().size() == 30, "Unverified Rilgar sea block count");
        return new Sea(grid, new Animation(period, frames), fog, exclusions);
    }

    /** Class identity and reached EE calls, independent of GS state. */
    private static void verifyController(List<Rac1LevelWater.Section> overlay, Edition edition) throws AssetFormatException {
        require(overlay.size() == 7, "Unexpected Rilgar sea overlay sections");
        var table = overlay.get(3).data();
        int at = 0, matches = 0;
        var identity = edition.identity;
        if (identity != null) require(overlay.get(3).address() == identity.tableAddress, "Wrong Rilgar class table");
        while (fits(table, at, 12) && table.getInt(at) != -1) {
            if (table.getInt(at) == CLASS_ID) {
                require(table.getInt(at + 4) == edition.update, "Unverified Rilgar sea handler");
                if (identity != null) require(identity.tableAddress + at == identity.classRow, "Wrong Rilgar sea class row");
                matches++;
            }
            at += 12;
        }
        require(fits(table, at, 12) && matches == 1, "Missing or duplicate Rilgar sea controller");
        if (identity != null) require(sha(slice(table, 0, at + 12)).equals(identity.tableSha256),
                "Unverified Rilgar sea class table");
        var text = overlay.get(6);
        for (var call : edition.calls) requireCall(text, call.site, call.target);
    }

    private static void requireCall(Rac1LevelWater.Section text, int site, int target) throws AssetFormatException {
        int offset = site - text.address();
        require(fits(text.data(), offset, 8) && fits(text.data(), target - text.address(), 4),
                "Missing Rilgar sea code range");
        int instruction = text.data().getInt(offset);
        require(instruction >>> 26 == 3 && (instruction & 0x03ffffff) << 2 == target,
                "Unverified Rilgar sea call");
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
