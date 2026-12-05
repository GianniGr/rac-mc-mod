package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.*;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.cache.Rac1DiscIdentity;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1CoreIndex;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelData;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscImage;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.world.phys.AABB;

/** Opt-in, common-side reader for RaC1 baked world collision. */
public final class Rac1StaticCollision {
    private static final int SECTOR = Rac1DiscTables.SECTOR_SIZE;
    private static final int MAX_INDEX = 1024 * 1024;
    private static final int MAX_CORE = 64 * 1024 * 1024;
    private static final int MAX_COLLISION = 8 * 1024 * 1024;

    private Rac1StaticCollision() {}

    /** A surface marker, in block coordinates; does not describe liquid depth, volume or flow. */
    public record WaterFace(TriangleMesh.Triangle triangle, int surfaceType) {}

    /** A verified, separately placed solid face, already transformed to block coordinates. */
    public record PlacedFace(TriangleMesh.Triangle triangle, int surfaceType) {}

    /** A typed, non-blocking contact face kept out of both movement collision and water. */
    public record ContactFace(TriangleMesh.Triangle triangle, int surfaceType) {}

    /** Counts of split, typed faces. The histogram excludes degenerate and repeated occurrences. */
    public record Census(int blockBytes, int cells, int storedFaces, int quads, int degenerateSplits,
            int heroGroups, Map<Integer, Integer> uniqueByType) {
        public Census {
            uniqueByType = Map.copyOf(uniqueByType);
        }
    }

    /** Full surface bytes index solid triangle IDs; only the baked prefix is level terrain. */
    public record Result(TriangleMesh mesh, List<Integer> solidSurfaceTypes, List<WaterFace> waterFaces,
            List<ContactFace> contactFaces, Optional<AABB> solidBounds, String geometrySha256, Census census,
            int bakedSolidCount, double blocksPerSourceUnit) {
        public Result {
            solidSurfaceTypes = List.copyOf(solidSurfaceTypes);
            waterFaces = List.copyOf(waterFaces);
            contactFaces = List.copyOf(contactFaces);
            if (solidSurfaceTypes.size() != mesh.size() || bakedSolidCount < 0 || bakedSolidCount > mesh.size()
                    || !(blocksPerSourceUnit >= 1.0 / 64 && blocksPerSourceUnit <= 64)) {
                throw new IllegalArgumentException("Invalid baked solid face metadata");
            }
        }
    }

    /**
     * Builds an immutable mesh from the selected retail level, in memory and off the game thread.
     * The caller owns the verified lease. No level is registered and no files are written.
     */
    public static Result load(Rac1MediaLease lease, int level, Rac1CollisionProfile profile)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        return load(lease, level, profile, null, List.of());
    }

    /** Select whole baked faces within a world-space region, then append verified world-space placements in order. */
    public static Result load(Rac1MediaLease lease, int level, Rac1CollisionProfile profile, AABB region,
            List<PlacedFace> placedSolids)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        lease.checkValid();
        boolean supported = Rac1DiscCatalog.supported().profiles().stream().anyMatch(disc ->
                disc.revision() == lease.revision() && disc.matchesImageSize(lease.imageSizeBytes())
                        && Rac1DiscIdentity.key(disc.revision(), disc).equals(lease.discKey()));
        require(supported, "Unsupported baked collision disc identity");
        Result result = decode(lease, level, profile, region, placedSolids);
        lease.checkValid();
        return result;
    }

    // Shared by the verified lease entry point and the in-memory archive fixture.
    static Result read(Rac1DiscImage image, int level, Rac1CollisionProfile profile)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        return decode(image, level, profile, null, List.of());
    }

    private static Result decode(Rac1DiscImage image, int level, Rac1CollisionProfile profile, AABB region,
            List<PlacedFace> placedSolids)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        Objects.requireNonNull(profile, "profile");
        require(level >= 0 && level < Rac1DiscTables.LEVEL_COUNT, "Invalid baked collision level ID");
        return Rac1CollisionTree.decode(readBlock(image, level), profile, region, placedSolids);
    }

    private static ByteBuffer readBlock(Rac1DiscImage image, int level)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        long imageSize = image.imageSizeBytes();
        require(imageSize >= (Rac1DiscTables.TOC_SECTOR + 6L) * SECTOR, "Missing collision disc table");
        long sector = Rac1DiscTables.read(image).levelSector(level);
        int headerSectors = (Rac1LevelHeader.HEADER_SIZE + SECTOR - 1) / SECTOR;
        require(sector >= Rac1DiscTables.TOC_SECTOR + 6 && sector <= imageSize / SECTOR - headerSectors,
                "Missing or out-of-range collision level header");
        Rac1LevelHeader header = Rac1LevelHeader.read(image, sector);
        long base = header.dataSector() * SECTOR;
        long size = (long) header.dataSectors() * SECTOR;
        require(header.id() == level && header.dataSector() >= Rac1DiscTables.TOC_SECTOR + 6
                && (header.dataSector() >= sector + headerSectors
                        || header.dataSector() + header.dataSectors() <= sector)
                && base <= imageSize - size, "Invalid collision level container identity or range");
        byte[] raw = image.readBytes(base, Rac1LevelData.HEADER_SIZE);
        Rac1LevelData data = Rac1LevelData.of(base, raw);
        require(data.coreIndexSize() >= Rac1CoreIndex.HEADER_SIZE && data.coreIndexSize() <= MAX_INDEX
                && data.coreDataSize() >= WadDecoder.HEADER_SIZE && data.coreDataSize() <= MAX_CORE,
                "Invalid collision core section size");
        checkCoreSections(view(raw), size, data);
        ByteBuffer indexBytes = view(image.readBytes(base + data.coreIndexOffset(), data.coreIndexSize()));
        Rac1CoreIndex index = Rac1CoreIndex.parse(indexBytes.array());
        int decodedSize = index.decompressedSize();
        int packedSize = indexBytes.getInt(0x88);
        require(decodedSize <= MAX_CORE && packedSize >= WadDecoder.HEADER_SIZE && packedSize <= data.coreDataSize(),
                "Invalid collision core WAD sizes");
        var collision = index.bakedCollisionRange();
        require(collision.size() >= 12 && collision.size() <= MAX_COLLISION, "Invalid baked collision extent");
        byte[] packed = image.readBytes(base + data.coreDataOffset(), packedSize);
        require(WadDecoder.compressedSize(packed) == packed.length, "Collision core WAD extent mismatch");
        return slice(view(WadDecoder.decode(packed, decodedSize)), collision.offset(), collision.size());
    }

    private static void checkCoreSections(ByteBuffer header, long extent, Rac1LevelData data)
            throws AssetFormatException {
        // Name the sections being read, and check that no other declared section aliases either.
        for (int field = 0; field < header.limit(); field += 8) {
            int start = header.getInt(field);
            int size = header.getInt(field + 4);
            if (size == 0) continue;
            require(start >= Rac1LevelData.HEADER_SIZE && size > 0 && start <= extent - size,
                    "Level section outside the collision core container");
            if (field != 0x10) {
                require(disjoint(start, size, data.coreIndexOffset(), data.coreIndexSize()),
                        "Overlapping collision core index");
            }
            if (field != 0x50) {
                require(disjoint(start, size, data.coreDataOffset(), data.coreDataSize()),
                        "Overlapping packed collision core");
            }
        }
    }

    private static boolean disjoint(int start, int size, int other, int otherSize) {
        return start + (long) size <= other || other + (long) otherSize <= start;
    }
}
