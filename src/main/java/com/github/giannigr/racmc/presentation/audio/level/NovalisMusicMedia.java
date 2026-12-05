package com.github.giannigr.racmc.presentation.audio.level;

import static com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables.SECTOR_SIZE;

import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Level 01 music and class-6 data only, read through the current fully verified selection. */
final class NovalisMusicMedia {
    private static final int LEVEL = 1;
    private static final int TABLE = 0x148;
    private static final int SLOTS = 15;
    private static final int GAMEPLAY_SECTORS = 250;
    private static final int[] BODY_BYTES = {
            96_800, 2_806_304, 193_440, 2_709_408, 193_568, 3_773_856, 151_392, 151_392, 151_408
    };
    private static final int FIRST_BOX = 45;
    private static final int SOUND_ROWS = 49;
    private static final int SOUND_STRIDE = 0x90;

    private record Edition(int gameplayField, int gameplayBytes, int compressedBytes) {}

    record Visit(NovalisMusicScore music, List<NovalisDryAmbience.Emitter> ambience) {}

    private NovalisMusicMedia() {}

    static NovalisMusicScore read(Rac1MediaLease lease) throws IOException, DiscFormatException, WadFormatException {
        return readVisit(lease).music();
    }

    static Visit readVisit(Rac1MediaLease lease) throws IOException, DiscFormatException, WadFormatException {
        var edition = switch (lease.revision()) {
            case NTSC_U_V1_00 -> new Edition(0x10, 1_430_528, 510_928);
            case PAL_V2_00 -> new Edition(0x18, 1_431_104, 511_578);
            default -> throw new IOException("Unsupported Novalis music edition");
        };
        lease.checkValid();
        long headerSector = Rac1DiscTables.read(lease).levelSector(LEVEL);
        long headerOffset = headerSector * SECTOR_SIZE;
        require(headerSector > Rac1DiscTables.TOC_SECTOR
                && fits(lease.imageSizeBytes(), headerOffset, 5L * SECTOR_SIZE), "level header range");
        byte[] headerBytes = lease.readSectors(headerSector, 5);
        var level = Rac1LevelHeader.of(headerBytes);
        require(level.id() == LEVEL, "level identity");
        ByteBuffer header = littleEndian(headerBytes);
        long[] music = trackOffsets(header, headerOffset);

        long gameplaySector = Integer.toUnsignedLong(header.getInt(edition.gameplayField));
        long gameplayOffset = gameplaySector * SECTOR_SIZE;
        int gameplayBytes = GAMEPLAY_SECTORS * SECTOR_SIZE;
        require(header.getInt(edition.gameplayField + 4) == GAMEPLAY_SECTORS
                && gameplayOffset >= headerOffset + 5L * SECTOR_SIZE
                && fits(lease.imageSizeBytes(), gameplayOffset, gameplayBytes), "gameplay WAD range");
        byte[] compressed = lease.readSectors(gameplaySector, GAMEPLAY_SECTORS);
        require(WadDecoder.compressedSize(compressed) == edition.compressedBytes, "compressed gameplay extent");
        byte[] gameplay = WadDecoder.decode(compressed, edition.gameplayBytes);
        ByteBuffer view = littleEndian(gameplay);
        List<NovalisMusicBox> boxes = boxes(view);
        ByteBuffer env = section(view, 0x88);
        require(env.limit() >= 0x40 && env.getInt(0) == 1 && env.getInt(0x38) == 0, "idle music binding");

        var pcm = new HashMap<Integer, byte[]>(BODY_BYTES.length);
        for (int slot = 0; slot < music.length; slot++) {
            long start = music[slot];
            byte[] vag = lease.readBytes(start, NovalisVag.HEADER_BYTES);
            int payloadBytes = NovalisVag.bodyBytes(vag);
            require(payloadBytes == BODY_BYTES[slot], "VAG slot extent");
            pcm.put(slot, NovalisVag.decode(lease.readBytes(start, NovalisVag.HEADER_BYTES + payloadBytes)));
        }
        List<NovalisDryAmbience.Emitter> ambience = List.of();
        try {
            ambience = NovalisDryAmbience.read(lease, Rac1LevelData.read(lease, level),
                    level.dataSectors() * (long) SECTOR_SIZE, view);
        } catch (IOException | DiscFormatException invalid) {
            LogUtils.getLogger().debug("Original Novalis local ambience unavailable", invalid);
        }
        lease.checkValid();
        return new Visit(new NovalisMusicScore(0, boxes, pcm), ambience);
    }

    static long[] trackOffsets(ByteBuffer header, long limit) throws IOException {
        require(header.limit() >= TABLE + SLOTS * Integer.BYTES, "music table length");
        long[] offsets = new long[BODY_BYTES.length];
        long next = -1;
        for (int i = 0; i < SLOTS; i++) {
            long start = Integer.toUnsignedLong(header.getInt(TABLE + i * Integer.BYTES)) * SECTOR_SIZE;
            if (i >= offsets.length) {
                require(start == 0, "unexpected music slot");
                continue;
            }
            int bytes = BODY_BYTES[i] + NovalisVag.HEADER_BYTES;
            long sectorBytes = ((bytes + SECTOR_SIZE - 1L) / SECTOR_SIZE) * SECTOR_SIZE;
            require(start >= (Rac1DiscTables.TOC_SECTOR + 6L) * SECTOR_SIZE
                    && (i == 0 || start == next) && fits(limit, start, sectorBytes), "music slot range");
            offsets[i] = start;
            next = start + sectorBytes;
        }
        return offsets;
    }

    static List<NovalisMusicBox> boxes(ByteBuffer gameplay) throws IOException {
        ByteBuffer sounds = section(gameplay, 0x0c);
        ByteBuffer table = section(gameplay, 0x54);
        ByteBuffer data = section(gameplay, 0x58);
        require(sounds.limit() >= 0x10 + SOUND_ROWS * SOUND_STRIDE && sounds.getInt(0) == SOUND_ROWS,
                "sound instance count");
        var boxes = new ArrayList<NovalisMusicBox>(SOUND_ROWS - FIRST_BOX);
        for (int row = 0; row < SOUND_ROWS; row++) {
            int at = 0x10 + row * SOUND_STRIDE;
            boolean music = sounds.getShort(at) == 6;
            require(music == (row >= FIRST_BOX), "class-6 instance identity");
            if (!music) continue;

            int pvar = sounds.getInt(at + 8);
            require(pvar == 52 + row - FIRST_BOX && fits(table.limit(), pvar * 8L, 8), "music pvar index");
            int offset = table.getInt(pvar * 8);
            int length = table.getInt(pvar * 8 + 4);
            require(length == 16 && fits(data.limit(), offset, length) && data.getInt(offset + 8) == 0,
                    "music pvar extent or initial arm");
            int left = data.getShort(offset + 12);
            int right = data.getShort(offset + 14);
            if (left == -1 && right == -1) continue; // Retail's all-ones disabled word.
            if (left == -1) left = right;
            if (right == -1) right = left;
            var negative = request(data.getInt(offset), left);
            var positive = request(data.getInt(offset + 4), right);

            Vec3 center = vector(sounds, at + 0x40, 4);
            Vec3 x = vector(sounds, at + 0x50, 16);
            Vec3 y = vector(sounds, at + 0x54, 16);
            Vec3 z = vector(sounds, at + 0x58, 16);
            require(x.dot(y.cross(z)) != 0, "singular music volume");
            boxes.add(NovalisMusicBox.fromSource(center, x, y, z, negative, positive));
        }
        return List.copyOf(boxes);
    }

    private static NovalisMusicBox.Request request(int track, int stinger) throws IOException {
        require((track == 0 || track == 2 || track == 4) && stinger >= 6 && stinger <= 8,
                "unverified track or stinger");
        return new NovalisMusicBox.Request(track, stinger);
    }

    static Vec3 vector(ByteBuffer bytes, int start, int stride) throws IOException {
        float x = bytes.getFloat(start), y = bytes.getFloat(start + stride), z = bytes.getFloat(start + 2 * stride);
        require(Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(z), "non-finite music volume");
        return new Vec3(x, y, z);
    }

    static ByteBuffer section(ByteBuffer gameplay, int field) throws IOException {
        require(gameplay.limit() >= 0x94, "gameplay header");
        int start = gameplay.getInt(field);
        require(start >= 0x94 && start < gameplay.limit(), "gameplay section offset");
        int end = gameplay.limit();
        for (int at = 0; at <= 0x8c; at += 4) {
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
        if (!valid) throw new IOException("Unexpected Novalis music " + field);
    }
}
