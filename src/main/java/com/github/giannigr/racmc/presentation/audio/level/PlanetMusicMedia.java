package com.github.giannigr.racmc.presentation.audio.level;

import static com.github.giannigr.racmc.presentation.audio.level.NovalisMusicMedia.section;
import static com.github.giannigr.racmc.presentation.audio.level.NovalisMusicMedia.vector;
import static com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables.SECTOR_SIZE;

import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Retail Aridia and Rilgar exterior banks and their class-6 walking triggers. */
enum PlanetMusicMedia {
    ARIDIA(AridiaLevel.SOURCE_LEVEL_ID, 24, 28,
            new Edition(0x10, 1_902_527, 1_910_559, 257, 525_709, 1_894_592, 1_550_994,
                    "1f29c0c7a7803765841e03a1e06ff73526efae139d8593498a19b7d4b391c1d6"),
            new Edition(0x18, 1_902_647, 1_910_937, 258, 526_449, 1_895_104, 1_550_979,
                    "b3f6b2da4fafa965d860b18058d6f948b94bef125f77cd61f43feab76b135b2e"),
            new int[]{96_800, 2_854_560, 179_232, 3_046_432, 161_312, 3_225_632, 151_232, 151_232, 151_232},
            new int[]{0, 1, 2, 3, 4, 5, 6, 7, 8}, "a3647c8d7357da7f517157bfc6b73583950428b47c08487bf60b2c72bd324f9a",
            List.of(new Crossing(0, 8, 4, 7), new Crossing(0, 8, 2, 6), new Crossing(2, 6, 0, 8))),
    RILGAR(5, 30, 36,
            new Edition(0x10, 1_928_409, 1_937_447, 282, 576_080, 1_810_176, 1_565_003,
                    "7687b55adbf5dc81766fcf7c28bea6afd4829e9b244e752220b91730e0d3fbba"),
            new Edition(0x18, 1_928_502, 1_937_808, 282, 576_373, 1_810_688, 1_564_988,
                    "e8f352a16033deff855c6f04498a5f345305ba39c9d2c00e7013b64859baf1fa"),
            new int[]{171_616, 2_916_672, 75_632, 2_419_232, 85_824, 2_916_800, 151_392, 151_392, 151_392},
            // Slots 2, 3 and 6 belong to the separate race program.
            new int[]{0, 1, 4, 5, 7, 8}, "f8824488d86ef0676cc513851e6ebbfa595d093c7d7323d2c440013fccd40220",
            List.of(new Crossing(0, 8, 4, 7), new Crossing(4, 7, 0, 8)));

    private static final int HEADER_SECTORS = 5;
    private static final int TRACK_TABLE = 0x148;
    private static final int TRACK_SLOTS = 15;
    private static final int SOUND_STRIDE = 0x90;
    private static final int OPENING = 0;

    record Edition(int gameplayField, int headerSector, int gameplaySector, int gameplaySectors,
                   int packedBytes, int gameplayBytes, int firstTrackSector, String gameplayHash) {}

    private record Crossing(NovalisMusicBox.Request negative, NovalisMusicBox.Request positive) {
        Crossing(int trackA, int cueA, int trackB, int cueB) {
            this(new NovalisMusicBox.Request(trackA, cueA), new NovalisMusicBox.Request(trackB, cueB));
        }
    }

    private final int level;
    private final int soundRows;
    private final int firstPvar;
    private final Edition ntsc;
    private final Edition pal;
    private final int[] bodyBytes;
    private final int[] walkingSlots;
    private final String walkingHash;
    private final List<Crossing> crossings;

    PlanetMusicMedia(int level, int soundRows, int firstPvar, Edition ntsc, Edition pal,
                     int[] bodyBytes, int[] walkingSlots, String walkingHash, List<Crossing> crossings) {
        this.level = level;
        this.soundRows = soundRows;
        this.firstPvar = firstPvar;
        this.ntsc = ntsc;
        this.pal = pal;
        this.bodyBytes = bodyBytes;
        this.walkingSlots = walkingSlots;
        this.walkingHash = walkingHash;
        this.crossings = crossings;
    }

    Edition edition(Rac1DiscRevision revision) {
        return switch (revision) {
            case NTSC_U_V1_00 -> ntsc;
            case PAL_V2_00 -> pal;
        };
    }

    NovalisMusicScore read(Rac1MediaLease lease) throws IOException, DiscFormatException, WadFormatException {
        lease.checkValid();
        Edition edition = edition(lease.revision());
        long headerSector = Rac1DiscTables.read(lease).levelSector(level);
        require(headerSector == edition.headerSector(), "level header sector");
        long imageSize = lease.imageSizeBytes();
        require(fits(imageSize, headerSector * SECTOR_SIZE, (long) HEADER_SECTORS * SECTOR_SIZE), "level header bounds");
        var offsets = trackOffsets(lease.readSectors(headerSector, HEADER_SECTORS), edition, imageSize);

        var packed = lease.readSectors(edition.gameplaySector(), edition.gameplaySectors());
        require(WadDecoder.compressedSize(packed) == edition.packedBytes(), "compressed gameplay length");
        var plain = WadDecoder.decode(packed, edition.gameplayBytes());
        var digest = sha256();
        require(edition.gameplayHash().equals(HexFormat.of().formatHex(digest.digest(plain))), "gameplay digest");
        var boxes = boxes(ByteBuffer.wrap(plain).order(ByteOrder.LITTLE_ENDIAN));

        // The bank fingerprint is SHA-256 over the binary SHA-256 of each walking slot in table order.
        var fingerprint = sha256();
        var pcm = new HashMap<Integer, byte[]>(walkingSlots.length);
        for (int slot : walkingSlots) {
            lease.checkValid();
            int payloadBytes = bodyBytes[slot];
            var header = lease.readBytes(offsets[slot], NovalisVag.HEADER_BYTES);
            require(NovalisVag.bodyBytes(header) == payloadBytes, "VAG slot extent");
            var decoded = NovalisVag.decode(lease.readBytes(offsets[slot], NovalisVag.HEADER_BYTES + payloadBytes));
            fingerprint.update(digest.digest(decoded));
            pcm.put(slot, decoded);
        }
        require(walkingHash.equals(HexFormat.of().formatHex(fingerprint.digest())), "exterior score digest");
        lease.checkValid();
        // Both retail startup paths select program 0; its following slot is the loop.
        return new NovalisMusicScore(OPENING, boxes, pcm);
    }

    long[] trackOffsets(byte[] bytes, Edition edition, long imageSize) throws IOException, DiscFormatException {
        require(Rac1LevelHeader.of(bytes).id() == level, "level identity");
        var header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int field = edition.gameplayField();
        long gameplaySector = Integer.toUnsignedLong(header.getInt(field));
        require(gameplaySector == edition.gameplaySector() && header.getInt(field + 4) == edition.gameplaySectors()
                && gameplaySector >= edition.headerSector() + HEADER_SECTORS
                && fits(imageSize, gameplaySector * SECTOR_SIZE, (long) edition.gameplaySectors() * SECTOR_SIZE),
                "gameplay bounds");

        long[] offsets = new long[bodyBytes.length];
        long expected = (long) edition.firstTrackSector() * SECTOR_SIZE;
        long headerAt = (long) edition.headerSector() * SECTOR_SIZE;
        for (int slot = 0; slot < TRACK_SLOTS; slot++) {
            long start = Integer.toUnsignedLong(header.getInt(TRACK_TABLE + slot * Integer.BYTES)) * SECTOR_SIZE;
            if (slot >= offsets.length) {
                require(start == 0, "unused track slot");
                continue;
            }
            int bytesOnDisc = NovalisVag.HEADER_BYTES + bodyBytes[slot];
            long aligned = ((bytesOnDisc + SECTOR_SIZE - 1L) / SECTOR_SIZE) * SECTOR_SIZE;
            require(start == expected && start >= (Rac1DiscTables.TOC_SECTOR + 6L) * SECTOR_SIZE
                    && fits(headerAt, start, aligned), "track range");
            offsets[slot] = start;
            expected += aligned;
        }
        return offsets;
    }

    List<NovalisMusicBox> boxes(ByteBuffer gameplay) throws IOException {
        var sounds = section(gameplay, 0x0c);
        var table = section(gameplay, 0x54);
        var data = section(gameplay, 0x58);
        require(sounds.limit() >= 0x10 + soundRows * SOUND_STRIDE && sounds.getInt(0) == soundRows, "sound row count");
        int firstBox = soundRows - crossings.size();
        var boxes = new ArrayList<NovalisMusicBox>(crossings.size());
        for (int row = 0; row < soundRows; row++) {
            int at = 0x10 + row * SOUND_STRIDE;
            boolean music = sounds.getShort(at) == 6;
            require(music == (row >= firstBox), "class-6 row identity");
            if (!music) continue;

            int crossing = row - firstBox;
            int pvar = sounds.getInt(at + 8);
            require(pvar == firstPvar + crossing && fits(table.limit(), pvar * 8L, 8), "music PVAR index");
            int offset = table.getInt(pvar * 8);
            require(table.getInt(pvar * 8 + 4) == 16 && fits(data.limit(), offset, 16)
                    && data.getInt(offset + 8) == 0, "music PVAR extent or initial arm");
            var authored = new Crossing(data.getInt(offset), data.getShort(offset + 12),
                    data.getInt(offset + 4), data.getShort(offset + 14));
            require(authored.equals(crossings.get(crossing)), "music crossing request");

            var center = vector(sounds, at + 0x40, 4);
            var x = vector(sounds, at + 0x50, 16);
            var y = vector(sounds, at + 0x54, 16);
            var z = vector(sounds, at + 0x58, 16);
            require(x.dot(y.cross(z)) != 0, "singular music volume");
            var world = this == ARIDIA ? AridiaLevel.sourceToWorld(center.x, center.y, center.z)
                    : RilgarCourseTransform.sourceToWorld(center.x, center.y, center.z);
            boxes.add(new NovalisMusicBox(world, worldProjection(x), worldProjection(y), worldProjection(z),
                    authored.negative(), authored.positive()));
        }
        return List.copyOf(boxes);
    }

    private Vec3 worldProjection(Vec3 sourceRow) {
        if (this == ARIDIA) return AridiaLevel.sourceToWorldDirection(sourceRow.x, sourceRow.y, sourceRow.z);
        return RilgarCourseTransform.sourceToWorldDirection(sourceRow.x, sourceRow.y, sourceRow.z)
                .scale(1 / RilgarCourseTransform.BLOCKS_PER_SOURCE_UNIT);
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException missing) {
            throw new AssertionError(missing);
        }
    }

    private static boolean fits(long limit, long at, long bytes) {
        return at >= 0 && bytes >= 0 && at <= limit - bytes;
    }

    private void require(boolean valid, String field) throws IOException {
        if (!valid) throw new IOException("Unexpected " + name() + " music " + field);
    }
}
