package com.github.giannigr.racmc.asset.level;

import static com.github.giannigr.racmc.asset.level.Rac1LevelBytes.*;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Verified controller metadata for NTSC L02; no strip geometry or render state is published. */
public final class AridiaLiquidMedia {
    static final int CLASS_ID = 854;
    private static final int OVERLAY_BYTES = 1_706_252;
    private static final String OVERLAY_SHA256 =
            "3b33fa9cd040085110aaf9133788bd10d2b96f47c7ddeff8760d034e920f801f";
    private static final int UPDATE = 0x2ea198;

    /** Original EE virtual addresses, not offsets into the art buffers. */
    public record Controller(int update, int initializeTable, int cullBlocks, int drawBlocks) {}

    private AridiaLiquidMedia() {}

    static Controller read(Rac1LevelMedia source, Rac1MediaLease lease) throws AssetFormatException, IOException {
        require(source.profile().level() == Rac1ArtLevel.ARIDIA
                && lease.revision() == Rac1DiscRevision.NTSC_U_V1_00, "Unverified Aridia liquid edition or level");
        var result = decode(source.overlay(lease));
        lease.checkValid();
        return result;
    }

    static Controller decode(ByteBuffer overlay) throws AssetFormatException {
        require(overlay.remaining() == OVERLAY_BYTES && OVERLAY_SHA256.equals(sha256(overlay)),
                "Unverified NTSC Aridia liquid overlay");
        var sections = Rac1LevelWater.overlay(overlay);
        require(sections.size() == 7, "Unexpected Aridia liquid overlay sections");
        int update = updateHandler(sections.get(3).data());
        var text = sections.get(6);
        return new Controller(update, callTarget(text, 0x2a40d8, 0x2a4058),
                callTarget(text, 0x2a48ac, 0x24f748), callTarget(text, 0x2a48b4, 0x24fa80));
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
