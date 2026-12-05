package com.github.giannigr.racmc.games.rac1.asset.novalis;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.asset.Rac1VendorAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1VendorPose;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1MobyPlacement;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisNpcSite;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisNpcProgress;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RealDiscNovalisNpcTest {
    @TempDir Path temp;

    @Test void ntsc() throws Exception { verify("RACMC_P159_NTSC", Rac1DiscRevision.NTSC_U_V1_00); }
    @Test void pal() throws Exception { verify("RACMC_P159_PAL", Rac1DiscRevision.PAL_V2_00); }

    private void verify(String variable, Rac1DiscRevision edition) throws Exception {
        String selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank(), "Private Novalis fixture not supplied");
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("unused-selection.properties"))) {
            media.verifyTemporarily(Path.of(selection)).get(90, TimeUnit.SECONDS);
            assertTrue(media.isReady());
            try (var lease = media.leaseCurrent()) {
                assertEquals(edition, lease.revision());
                poses(lease);
                sceneEvidence(lease, edition == Rac1DiscRevision.PAL_V2_00);
                terms(lease, edition == Rac1DiscRevision.PAL_V2_00);
            }
        }
    }

    private static void poses(Rac1MediaLease lease) throws Exception {
        var sites = List.of(NovalisNpcSite.GADGETRON, NovalisNpcSite.PLUMBER);
        var placements = Rac1MobyPlacement.read(lease, Rac1ArtLevel.NOVALIS,
                sites.stream().map(NovalisNpcSite::row).toList());
        for (int i = 0; i < sites.size(); i++) {
            var site = sites.get(i);
            var row = placements.get(i);
            assertEquals(site.classId(), row.classId());
            assertEquals(site.source().x, row.sourcePose().x(), 1e-5);
            assertEquals(site.source().y, row.sourcePose().y(), 1e-5);
            assertEquals(site.source().z, row.sourcePose().z(), 1e-5);
        }
        var art = NovalisNpcArt.read(lease);
        for (var entry : art.values()) {
            var mesh = entry.actor().mesh();
            float[] positions = new float[mesh.positions().length];
            float[] normals = new float[positions.length];
            assertTrue(entry.actor().textures().length > 0);
            Rac1AnimationEvaluator.pose(mesh, Rac1AnimationEvaluator.evaluate(entry.actor().skeleton(),
                    entry.idle(), 0, 1), positions, normals);
            for (int i = 0; i < positions.length; i++) {
                assertTrue(Float.isFinite(positions[i]) && Float.isFinite(normals[i]));
            }
        }
        var assets = Rac1LevelAssets.load(lease, 1);
        var vendor = new Rac1VendorAsset(Rac1AssetExtractor.readAnimatedAsset(assets, 11),
                Rac1AssetExtractor.readAnimatedAsset(assets, 1143));
        var body = vendor.body();
        var near = java.util.Arrays.stream(body.animations()).filter(clip -> clip.name().equals("sequence_1"))
                .findFirst().orElseThrow();
        assertEquals(1, near.keyCount());
        var mesh = body.mesh();
        var nearPositions = new float[mesh.positions().length];
        Rac1AnimationEvaluator.pose(mesh, Rac1AnimationEvaluator.evaluate(body.skeleton(), near, 0, 1),
                nearPositions, new float[nearPositions.length]);
        // The installed geometry is identical at rest; the spawned logo distinguishes the approach.
        assertArrayEquals(Rac1VendorPose.closed(vendor).positions(), nearPositions);
    }

    private static void sceneEvidence(Rac1MediaLease lease, boolean pal) throws Exception {
        long sector = Rac1DiscTables.read(lease).levelSector(1);
        var header = ByteBuffer.wrap(lease.readSectors(sector, 5)).order(ByteOrder.LITTLE_ENDIAN);
        int plumber = 0x184, chairman = 0x184 + 4 * 0x250;
        voice(lease, header.getInt(plumber), 979472,
                "c76a0bb0262719e8527a47ff48d08eb3d62f32162ea71b2d4bd952c3718cdf81");
        voice(lease, header.getInt(chairman), 651040,
                "42cd7349d0c3ffa519ea6a2b6fbcf69b6291c9ca51710f77defcf42a3aedf60e");
        int directory = chairman + (pal ? 0x134 : 0x18);
        int sector6 = header.getInt(directory + 6 * 4);
        int sector7 = header.getInt(directory + 7 * 4);
        var chunk = ByteBuffer.wrap(WadDecoder.decode(lease.readSectors(sector6, sector7 - sector6), -1))
                .order(ByteOrder.LITTLE_ENDIAN);
        int actor = chunk.getInt(20 + 2 * 4);
        var site = NovalisNpcSite.CHAIRMAN;
        assertEquals(site.classId(), chunk.getInt(actor));
        int tracks = chunk.getInt(actor + 12);
        assertEquals(site.source().x, chunk.getFloat(tracks), 1e-5);
        assertEquals(site.source().y, chunk.getFloat(tracks + 4), 1e-5);
        assertEquals(site.source().z, chunk.getFloat(tracks + 8), 1e-5);
    }

    private static void voice(Rac1MediaLease lease, int sector, int length, String hash) throws Exception {
        byte[] raw = lease.readBytes(2048L * sector, 48 + length);
        var vag = ByteBuffer.wrap(raw);
        assertEquals(0x56414770, vag.getInt(0));
        assertEquals(length, vag.getInt(12));
        assertEquals(44056, vag.getInt(16));
        assertEquals(hash, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw)));
    }

    private static void terms(Rac1MediaLease lease, boolean pal) throws Exception {
        long sector = Rac1DiscTables.read(lease).levelSector(1);
        var header = ByteBuffer.wrap(lease.readSectors(sector, 1)).order(ByteOrder.LITTLE_ENDIAN);
        long level = 2048L * header.getInt(8);
        var directory = ByteBuffer.wrap(lease.readBytes(level, 8)).order(ByteOrder.LITTLE_ENDIAN);
        byte[] raw = lease.readBytes(level + directory.getInt(0), directory.getInt(4));
        var overlay = ByteBuffer.wrap(WadDecoder.isWad(raw) ? WadDecoder.decode(raw, -1) : raw)
                .order(ByteOrder.LITTLE_ENDIAN);
        int table = pal ? 0x65788 : 0x655f8;
        int[] rangePrefix = {0, 2, 15, 19, 34, 37, 46, 50};
        for (int i = 0; i < rangePrefix.length; i++) {
            assertEquals(rangePrefix[i], overlay.getInt(table + 43 * 0x18 + i * 4));
        }
        assertEquals(NovalisNpcProgress.INFOBOT_PRICE, overlay.getInt(table + 37 * 0x18));
        assertEquals(Rac1ShopOffer.PYROCITOR.stock().weaponPrice(), overlay.getInt(table + 16 * 0x18));
        assertEquals(Rac1ShopOffer.BOMB_AMMO.stock().unitPrice(false), overlay.getShort(table + 10 * 0x18 + 8));
        assertEquals(Rac1ShopOffer.PYROCITOR.stock().unitPrice(false), overlay.getShort(table + 16 * 0x18 + 8));
    }
}
