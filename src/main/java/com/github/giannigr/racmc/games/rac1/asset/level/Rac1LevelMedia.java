package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.*;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1CoreIndex;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Bounded, transient RaC1 art sections shared by level and Gold Weapons room import.
 * Format facts: OpenRAC 84bd565 tools/extract/level.py,
 * ReRAC ae1e343 docs/formats/{disc_layout,wad_layouts_rac1,occlusion_rac1}.md.
 */
public final class Rac1LevelMedia {
    private static final int SECTOR_BYTES = Rac1DiscTables.SECTOR_SIZE;
    private final Rac1LevelProfile profile;
    private final Rac1LevelAssets assets;
    private final Rac1LevelData data;
    private final ByteBuffer index, gameplay, mapping, normalTable;
    private final long containerBase;
    private final int overlayOffset, overlaySize;

    private Rac1LevelMedia(Rac1LevelProfile profile, Rac1LevelAssets assets, Rac1LevelData data, ByteBuffer index,
            ByteBuffer gameplay, ByteBuffer mapping, ByteBuffer normalTable,
            long containerBase, int overlayOffset, int overlaySize) {
        this.profile = profile;
        this.assets = assets;
        this.data = data;
        this.index = index;
        this.gameplay = gameplay;
        this.mapping = mapping;
        this.normalTable = normalTable;
        this.containerBase = containerBase;
        this.overlayOffset = overlayOffset;
        this.overlaySize = overlaySize;
    }

    public static Rac1LevelMedia readNovalisRoom(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        return read(lease, Rac1ArtLevel.NOVALIS);
    }

    static Rac1LevelMedia read(Rac1MediaLease lease, Rac1ArtLevel level)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        var archive = locate(lease, level);
        var data = archive.data();
        byte[] index = lease.readBytes(archive.base() + data.coreIndexOffset(), data.coreIndexSize());
        var assets = Rac1LevelAssets.loadGraphics(lease, level.number(), data, index, archive.sizes().coreBytes());
        var gameplay = gameplay(lease, archive);
        byte[] mapping = lease.readSectors(archive.mappingSector(), archive.sizes().mappingSectors());
        byte[] boot = lease.readFile(archive.region().boot(), 2 * 1024 * 1024);
        var normals = readNormalTable(view(boot), lease.revision() == Rac1DiscRevision.NTSC_U_V1_00);
        lease.checkValid();
        return new Rac1LevelMedia(Rac1LevelProfile.of(level), assets, data, view(index), gameplay, view(mapping), normals,
                archive.base(), archive.overlayOffset(), archive.overlaySize());
    }

    static ByteBuffer readGameplay(Rac1MediaLease lease, Rac1ArtLevel level)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        var gameplay = gameplay(lease, locate(lease, level));
        lease.checkValid();
        return gameplay;
    }

    private static ByteBuffer gameplay(Rac1MediaLease lease, ArchiveLocation archive)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        return view(WadDecoder.decode(lease.readSectors(archive.gameplaySector(), archive.sizes().gameplaySectors()),
                archive.sizes().gameplayBytes()));
    }

    private static ArchiveLocation locate(Rac1MediaLease lease, Rac1ArtLevel level)
            throws AssetFormatException, DiscFormatException, IOException {
        lease.checkValid();
        var profile = Rac1LevelProfile.of(level);
        var archive = profile.archive(lease.revision());
        var region = switch (lease.revision()) {
            case NTSC_U_V1_00 -> new Region(0x10, "SCUS_971.99");
            case PAL_V2_00 -> new Region(0x18, "SCES_509.16");
            default -> throw new AssetFormatException("Unsupported RaC1 art disc revision.");
        };
        var tables = Rac1DiscTables.read(lease);
        long headerSector = tables.levelSector(level.number());
        require(headerSector > 0, "Level header is missing");
        byte[] headerBytes = lease.readSectors(headerSector, 5);
        Rac1LevelHeader header = Rac1LevelHeader.of(headerBytes);
        require(header.id() == level.number() && header.dataSector() == headerSector + 5
                && header.dataSectors() == archive.containerSectors(), "Invalid level container identity or size");
        long base = header.dataSector() * SECTOR_BYTES;
        int extent = archive.containerSectors() * SECTOR_BYTES;
        require(base <= lease.imageSizeBytes() - extent, "Level container extends outside the image");
        byte[] dataHeader = lease.readBytes(base, Rac1LevelData.HEADER_SIZE);
        var data = Rac1LevelData.of(base, dataHeader);
        require(data.coreIndexSize() == archive.indexBytes() && data.coreDataSize() == archive.packedCoreBytes()
                && data.gsRamSize() == archive.gsBytes(), "Unexpected level section sizes");
        section(data.coreIndexOffset(), data.coreIndexSize(), extent);
        section(data.gsRamOffset(), data.gsRamSize(), extent);
        section(data.coreDataOffset(), data.coreDataSize(), extent);
        require(data.coreIndexOffset() + data.coreIndexSize() <= data.gsRamOffset()
                && data.gsRamOffset() + data.gsRamSize() <= data.coreDataOffset(), "Overlapping artwork sections");
        var sections = view(dataHeader);
        int overlayOffset = sections.getInt(0), overlaySize = sections.getInt(4);
        section(overlayOffset, overlaySize, extent);
        require(overlaySize > 16 && overlaySize <= 2 * 1024 * 1024
                && overlayOffset + overlaySize <= data.coreIndexOffset(), "Invalid level overlay extent");
        var headerView = view(headerBytes);
        long ntscGameplay = header.dataSector() + archive.containerSectors();
        long palGameplay = ntscGameplay + archive.gameplaySectors();
        long mappingSector = palGameplay + archive.gameplaySectors();
        checkRange(lease.imageSizeBytes(), headerView, 0x10, ntscGameplay, archive.gameplaySectors());
        checkRange(lease.imageSizeBytes(), headerView, 0x18, palGameplay, archive.gameplaySectors());
        checkRange(lease.imageSizeBytes(), headerView, 0x20, mappingSector, archive.mappingSectors());
        return new ArchiveLocation(archive, region, data, base, overlayOffset, overlaySize,
                headerView.getInt(region.gameplayField()), mappingSector);
    }

    private record Region(int gameplayField, String boot) {}
    private record ArchiveLocation(Rac1LevelProfile.Archive sizes, Region region, Rac1LevelData data,
                                   long base, int overlayOffset, int overlaySize,
                                   long gameplaySector, long mappingSector) {}

    static void section(int offset, int size, int extent) throws AssetFormatException {
        require(offset >= Rac1LevelData.HEADER_SIZE && size > 0 && offset <= extent - size,
                "Artwork section extends outside its container");
    }

    static void checkRange(long imageSize, ByteBuffer header, int field, long sector, int sectors)
            throws AssetFormatException {
        require(sector > 0 && header.getInt(field) == sector && header.getInt(field + 4) == sectors
                && (sector + sectors) * SECTOR_BYTES <= imageSize, "Invalid native level disc range");
    }

    Rac1LevelProfile profile() { return profile; }

    Rac1LevelAssets assets() { return assets; }

    Rac1LevelData data() { return data; }

    public ByteBuffer index() { return index; }

    public Rac1CoreIndex coreIndex() { return assets.coreIndex(); }

    public byte[] coreBytes() { return assets.coreData(); }

    public byte[] gsBytes() { return assets.gsRam(); }

    public ByteBuffer gameplay() { return gameplay; }

    public ByteBuffer normalTable() { return normalTable; }

    public ByteBuffer mapping() { return mapping; }

    ByteBuffer overlay(Rac1MediaLease lease) throws IOException {
        return view(lease.readBytes(containerBase + overlayOffset, overlaySize));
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

}
