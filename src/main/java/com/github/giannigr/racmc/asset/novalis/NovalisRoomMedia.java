package com.github.giannigr.racmc.asset.novalis;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.disc.DiscFormatException;
import com.github.giannigr.racmc.disc.Rac1CoreIndex;
import com.github.giannigr.racmc.disc.Rac1DiscTables;
import com.github.giannigr.racmc.disc.Rac1LevelData;
import com.github.giannigr.racmc.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import com.github.giannigr.racmc.wad.WadDecoder;
import com.github.giannigr.racmc.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Transient Novalis L01 sections. Format facts: OpenRAC 84bd565 tools/extract/level.py,
 * ReRAC ae1e343 docs/formats/{disc_layout,wad_layouts_rac1,occlusion_rac1}.md.
 */
record NovalisRoomMedia(ByteBuffer index, Rac1CoreIndex coreIndex, byte[] coreBytes, byte[] gsBytes,
                        ByteBuffer gameplay, ByteBuffer mapping, ByteBuffer normalTable) {
    private static final int LEVEL = 1;
    private static final int SECTOR_BYTES = 2048;

    static NovalisRoomMedia read(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        var region = switch (lease.revision()) {
            case NTSC_U_V1_00 -> new Region(0x10, 1_430_528, "SCUS_971.99");
            case PAL_V2_00 -> new Region(0x18, 1_431_104, "SCES_509.16");
            default -> throw new AssetFormatException("Unsupported Novalis room disc revision.");
        };
        var tables = Rac1DiscTables.read(lease);
        long headerSector = tables.levelSector(LEVEL);
        require(headerSector > 0, "Level 01 header is missing");
        byte[] headerBytes = lease.readSectors(headerSector, 5);
        Rac1LevelHeader header = Rac1LevelHeader.of(headerBytes);
        require(header.id() == LEVEL && header.dataSectors() <= 10_000, "Invalid Level 01 header");
        var data = Rac1LevelData.read(lease, header);
        require(data.coreIndexSize() <= 1024 * 1024 && data.coreDataSize() <= 20 * 1024 * 1024
                && data.gsRamSize() > 0 && data.gsRamSize() <= 1024 * 1024, "Invalid Level 01 section sizes");
        byte[] index = lease.readBytes(data.base() + data.coreIndexOffset(), data.coreIndexSize());
        var coreIndex = Rac1CoreIndex.parse(index);
        require(coreIndex.decompressedSize() <= 24 * 1024 * 1024, "Level 01 core exceeds room import limit");
        byte[] core = WadDecoder.decode(lease.readBytes(data.base() + data.coreDataOffset(),
                data.coreDataSize()), coreIndex.decompressedSize());
        byte[] gs = lease.readBytes(data.base() + data.gsRamOffset(), data.gsRamSize());
        var headerView = view(headerBytes);
        byte[] gameplay = WadDecoder.decode(readRange(lease, headerView, region.gameplayField(), 256),
                region.gameplayBytes());
        byte[] mapping = readRange(lease, headerView, 0x20, 16);
        byte[] boot = lease.readFile(region.boot(), 2 * 1024 * 1024);
        return new NovalisRoomMedia(view(index), coreIndex, core, gs, view(gameplay), view(mapping),
                readNormalTable(view(boot), lease.revision() == Rac1DiscRevision.NTSC_U_V1_00));
    }

    private record Region(int gameplayField, int gameplayBytes, String boot) {}

    private static byte[] readRange(Rac1MediaLease lease, ByteBuffer header, int field, int limit)
            throws AssetFormatException, IOException {
        int sector = header.getInt(field);
        int count = header.getInt(field + 4);
        require(sector > 0 && count > 0 && count <= limit
                && (sector + (long) count) * SECTOR_BYTES <= lease.imageSizeBytes(),
                "Invalid native Level 01 disc range");
        return lease.readSectors(sector, count);
    }

    private static ByteBuffer readNormalTable(ByteBuffer boot, boolean ntsc) throws AssetFormatException {
        // ReRAC's retail EE normal LUT is at NTSC boot VA 0x165500. Also identify the table by
        // its full sine/cosine sequence: PAL addresses need not match the NTSC executable.
        int preferred = ntsc ? elfOffset(boot, 0x165500) : -1;
        if (normalTableAt(boot, preferred)) {
            return slice(boot, preferred, 2048);
        }
        int found = -1;
        for (int at = 0; at <= boot.limit() - 2048; at += 4) {
            if (boot.getInt(at) == 0x3f800000 && normalTableAt(boot, at)) {
                require(found < 0, "Ambiguous retail normal lookup table");
                found = at;
            }
        }
        require(found >= 0, "Missing retail normal lookup table");
        return slice(boot, found, 2048);
    }

    private static int elfOffset(ByteBuffer boot, int address) throws AssetFormatException {
        require(boot.limit() >= 52 && boot.getInt(0) == 0x464c457f && boot.get(4) == 1
                && boot.get(5) == 1, "Invalid retail boot ELF");
        int start = boot.getInt(28);
        int stride = u16(boot, 42);
        int count = u16(boot, 44);
        require(stride >= 32 && fits(boot, start, (long) stride * count), "Invalid retail ELF segments");
        for (int i = 0; i < count; i++) {
            int at = start + i * stride;
            int delta = address - boot.getInt(at + 8);
            int size = boot.getInt(at + 16);
            int offset = boot.getInt(at + 4);
            if (boot.getInt(at) == 1 && delta >= 0 && delta <= size - 2048 && fits(boot, offset, size)) {
                return offset + delta;
            }
        }
        return -1;
    }

    private static boolean normalTableAt(ByteBuffer boot, int at) {
        if (!fits(boot, at, 2048)) {
            return false;
        }
        for (int step = 0; step < 256; step++) {
            double angle = step * (Math.PI / 128);
            if (!(Math.abs(boot.getFloat(at + step * 8) - Math.cos(angle)) < 0.00001
                    && Math.abs(boot.getFloat(at + step * 8 + 4) - Math.sin(angle)) < 0.00001)) {
                return false;
            }
        }
        return true;
    }

    static ByteBuffer view(byte[] bytes) {
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    static ByteBuffer slice(ByteBuffer bytes, int start, int length) throws AssetFormatException {
        require(fits(bytes, start, length), "Section extends outside its container");
        return bytes.slice(start, length).order(ByteOrder.LITTLE_ENDIAN);
    }

    static boolean fits(ByteBuffer bytes, long start, long length) {
        return start >= 0 && length >= 0 && start <= bytes.limit() - length;
    }

    static int u16(ByteBuffer bytes, int at) {
        return Short.toUnsignedInt(bytes.getShort(at));
    }

    static int u8(ByteBuffer bytes, int at) {
        return Byte.toUnsignedInt(bytes.get(at));
    }

    static void require(boolean valid, String why) throws AssetFormatException {
        if (!valid) {
            throw new AssetFormatException("Novalis room: " + why + ".");
        }
    }
}
