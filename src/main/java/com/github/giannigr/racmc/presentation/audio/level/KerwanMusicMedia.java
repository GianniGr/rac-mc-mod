package com.github.giannigr.racmc.presentation.audio.level;

import static com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables.SECTOR_SIZE;

import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Level 03 verified bank and class-6 box binding for the existing original-music player. */
final class KerwanMusicMedia {
    private static final int LEVEL = 3;
    private static final int TRACK_TABLE = 0x148;
    private static final int TRACK_SLOTS = 15;
    private static final int MAX_ADPCM_BYTES = 6 * 1024 * 1024;
    private static final int GAMEPLAY_SECTORS = 312;
    private static final int SOUND_ROWS = 22;
    private static final int SOUND_STRIDE = 0x90;
    private static final int FIRST_BOX = 20;
    private static final int[] BODY_BYTES = {
            179_232, 5_824_032, 179_232, 3_225_632, 44_832, 1_478_432, 151_392, 151_376, 151_376
    };
    // The other validated slots are the train cue and program. The walking route never acquires them.
    private static final int[] WALKING_SLOTS = {0, 1, 2, 3, 6, 8};

    private record Edition(int gameplayField, int gameplayBytes, int packedBytes, int firstTrackSector) {
        static Edition of(Rac1DiscRevision revision) {
            return switch (revision) {
                case NTSC_U_V1_00 -> new Edition(0x10, 2_395_648, 637_467, 1_555_889);
                case PAL_V2_00 -> new Edition(0x18, 2_396_160, 638_028, 1_555_874);
            };
        }
    }

    record Bank(ByteBuffer trackTable, long[] trackOffsets, long gameplaySector) {}

    private KerwanMusicMedia() {}

    static NovalisMusicScore read(Rac1MediaLease lease) throws IOException, DiscFormatException, WadFormatException {
        var bank = readBank(lease);
        var edition = Edition.of(lease.revision());
        var compressed = lease.readSectors(bank.gameplaySector(), GAMEPLAY_SECTORS);
        require(WadDecoder.compressedSize(compressed) == edition.packedBytes(), "compressed gameplay length");
        var gameplay = WadDecoder.decode(compressed, edition.gameplayBytes());
        var boxes = boxes(littleEndian(gameplay));
        var pcm = new HashMap<Integer, byte[]>(WALKING_SLOTS.length);
        for (int slot : WALKING_SLOTS) {
            pcm.put(slot, readTrack(lease, bank, slot));
        }
        lease.checkValid();
        return new NovalisMusicScore(0, boxes, pcm);
    }

    static Bank readBank(Rac1MediaLease lease) throws IOException, DiscFormatException {
        lease.checkValid();
        var edition = Edition.of(lease.revision());
        long headerSector = Rac1DiscTables.read(lease).levelSector(LEVEL);
        long imageBytes = lease.imageSizeBytes();
        long headerAt = headerSector * SECTOR_SIZE;
        require(headerSector > Rac1DiscTables.TOC_SECTOR && fits(imageBytes, headerAt, 5L * SECTOR_SIZE),
                "level header bounds");
        var bytes = lease.readSectors(headerSector, 5);
        require(Rac1LevelHeader.of(bytes).id() == LEVEL, "level identity");
        var header = littleEndian(bytes);
        var tracks = header.slice(TRACK_TABLE, TRACK_SLOTS * Integer.BYTES).asReadOnlyBuffer()
                .order(ByteOrder.LITTLE_ENDIAN);
        var offsets = trackOffsets(tracks, edition.firstTrackSector(), headerAt);

        int field = edition.gameplayField();
        long gameplaySector = Integer.toUnsignedLong(header.getInt(field));
        require(header.getInt(field + 4) == GAMEPLAY_SECTORS && gameplaySector >= headerSector + 5
                && fits(imageBytes, gameplaySector * SECTOR_SIZE, (long) GAMEPLAY_SECTORS * SECTOR_SIZE),
                "gameplay bounds");
        return new Bank(tracks, offsets, gameplaySector);
    }

    static long[] trackOffsets(ByteBuffer table, int firstTrackSector, long headerAt) throws IOException {
        require(table.limit() == TRACK_SLOTS * Integer.BYTES, "track table size");
        var offsets = new long[BODY_BYTES.length];
        long expected = (long) firstTrackSector * SECTOR_SIZE;
        for (int slot = 0; slot < TRACK_SLOTS; slot++) {
            long start = Integer.toUnsignedLong(table.getInt(slot * Integer.BYTES)) * SECTOR_SIZE;
            if (slot >= offsets.length) {
                require(start == 0, "unused track slot");
                continue;
            }
            int bytes = NovalisVag.HEADER_BYTES + BODY_BYTES[slot];
            long aligned = ((bytes + SECTOR_SIZE - 1L) / SECTOR_SIZE) * SECTOR_SIZE;
            require(start == expected && start >= (Rac1DiscTables.TOC_SECTOR + 6L) * SECTOR_SIZE
                    && fits(headerAt, start, aligned), "track range");
            offsets[slot] = start;
            expected = start + aligned;
        }
        return offsets;
    }

    static byte[] readTrack(Rac1MediaLease lease, Bank bank, int slot) throws IOException {
        long start = bank.trackOffsets()[slot];
        byte[] header = lease.readBytes(start, NovalisVag.HEADER_BYTES);
        int bytes = NovalisVag.bodyBytes(header, MAX_ADPCM_BYTES);
        require(bytes == BODY_BYTES[slot], "VAG slot extent");
        return NovalisVag.decode(lease.readBytes(start, NovalisVag.HEADER_BYTES + bytes), MAX_ADPCM_BYTES);
    }

    static List<NovalisMusicBox> boxes(ByteBuffer gameplay) throws IOException {
        var sounds = section(gameplay, 0x0c);
        var pvarTable = section(gameplay, 0x54);
        var pvarData = section(gameplay, 0x58);
        require(sounds.limit() >= 0x10 + SOUND_ROWS * SOUND_STRIDE && sounds.getInt(0) == SOUND_ROWS,
                "sound row count");
        int environmentRows = 0;
        for (int row = 0; row < FIRST_BOX; row++) {
            int soundClass = sounds.getShort(0x10 + row * SOUND_STRIDE);
            require(soundClass == 0 || soundClass == 3, "unexpected sound row");
            if (soundClass == 3) environmentRows++;
        }
        require(environmentRows == 2, "environment row count");

        var boxes = new ArrayList<NovalisMusicBox>(SOUND_ROWS - FIRST_BOX);
        for (int row = FIRST_BOX; row < SOUND_ROWS; row++) {
            int at = 0x10 + row * SOUND_STRIDE;
            require(sounds.getShort(at) == 6, "music box class");
            int pvar = sounds.getInt(at + 8);
            require(pvar == 54 + row - FIRST_BOX && fits(pvarTable.limit(), pvar * 8L, 8), "music box pvar index");
            int offset = pvarTable.getInt(pvar * 8);
            require(pvarTable.getInt(pvar * 8 + 4) == 16 && fits(pvarData.limit(), offset, 16), "music box pvar");
            int trackA = pvarData.getInt(offset);
            int trackB = pvarData.getInt(offset + 4);
            int cueA = pvarData.getShort(offset + 12);
            int cueB = pvarData.getShort(offset + 14);
            require(trackA == 0 && trackB == 2 && cueA == 8 && cueB == 6 && pvarData.getInt(offset + 8) == 0,
                    "music box request");
            var center = vector(sounds, at + 0x40, 4);
            var x = vector(sounds, at + 0x50, 16);
            var y = vector(sounds, at + 0x54, 16);
            var z = vector(sounds, at + 0x58, 16);
            require(x.dot(y.cross(z)) != 0, "singular music box");
            boxes.add(new NovalisMusicBox(KerwanLevel.sourceToWorld(center.x, center.y, center.z),
                    worldProjection(x), worldProjection(y), worldProjection(z),
                    new NovalisMusicBox.Request(trackA, cueA), new NovalisMusicBox.Request(trackB, cueB)));
        }
        return List.copyOf(boxes);
    }

    private static Vec3 worldProjection(Vec3 sourceRow) {
        return KerwanLevel.sourceToWorldDirection(sourceRow.x, sourceRow.y, sourceRow.z)
                .scale(1 / KerwanLevel.BLOCKS_PER_SOURCE_UNIT);
    }

    private static Vec3 vector(ByteBuffer bytes, int at, int stride) throws IOException {
        float x = bytes.getFloat(at);
        float y = bytes.getFloat(at + stride);
        float z = bytes.getFloat(at + 2 * stride);
        require(Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z), "nonfinite music box");
        return new Vec3(x, y, z);
    }

    private static ByteBuffer section(ByteBuffer gameplay, int field) throws IOException {
        require(gameplay.limit() >= 0x94, "truncated gameplay header");
        int start = gameplay.getInt(field);
        require(start >= 0x94 && start < gameplay.limit(), "gameplay section offset");
        int end = gameplay.limit();
        for (int at = 0; at <= 0x8c; at += Integer.BYTES) {
            int pointer = gameplay.getInt(at);
            if (pointer > start && pointer < end) end = pointer;
        }
        return gameplay.slice(start, end - start).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static ByteBuffer littleEndian(byte[] bytes) {
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    private static boolean fits(long limit, long at, long bytes) {
        return at >= 0 && bytes >= 0 && at <= limit - bytes;
    }

    private static void require(boolean valid, String field) throws IOException {
        if (!valid) throw new IOException("Unexpected Kerwan music " + field);
    }
}
