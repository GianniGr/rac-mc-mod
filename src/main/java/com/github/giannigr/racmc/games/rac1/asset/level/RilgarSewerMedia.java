package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.slice;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCollisionProfile;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import com.github.giannigr.racmc.gameplay.swingshot.AuthoredVersaTargets;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotTarget.Kind;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;

/** Level 05 blockless targets, verified on the same lease as the admitted district collision. */
public final class RilgarSewerMedia {
    public static final AuthoredVersaTargets PLACEMENTS = new AuthoredVersaTargets(
            Rac1ArtLevel.RILGAR_RACE_COURSE, RilgarCollisionProfile.DISTRICT, 0x72696c6761720002L,
            RilgarCourseTransform::sourceToWorld, List.of(
                    new AuthoredVersaTargets.Entry(1029, 58, Kind.PULL, 273.043945f, 171.432388f, 71.806969f),
                    new AuthoredVersaTargets.Entry(1030, 59, Kind.SWING, 300.039642f, 157.714737f, 70.510002f),
                    new AuthoredVersaTargets.Entry(1031, 60, Kind.SWING, 317.61438f, 145.289093f, 70.510002f)));
    private static final List<Integer> PARAMETERS = List.of(1066, 1067, 1068);

    private RilgarSewerMedia() {}

    public static AuthoredVersaTargets prepareTargets(Rac1MediaLease lease, Rac1StaticCollision.Result baked)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        requireEdition(lease.revision(), baked.geometrySha256());
        var gameplay = Rac1LevelMedia.readGameplay(lease, PLACEMENTS.artLevel());
        var placements = Rac1LevelDecode.table(gameplay, 0x44,
                Rac1LevelProfile.of(PLACEMENTS.artLevel()).mobys(), Rac1LevelMobys.STRIDE);
        return targets(gameplay, placements);
    }

    static AuthoredVersaTargets targets(ByteBuffer gameplay, ByteBuffer placements) throws AssetFormatException {
        int index = 0;
        for (int row = 0; row < placements.limit() / Rac1LevelMobys.STRIDE; row++) {
            int classId = Rac1MobyPlacement.classId(placements, row);
            if (classId != Kind.PULL.classId() && classId != Kind.SWING.classId()) continue;
            require(index < PLACEMENTS.entries().size(), "Unexpected Rilgar Versa placement");
            var expected = PLACEMENTS.entries().get(index);
            int at = row * Rac1LevelMobys.STRIDE;
            int parameter = placements.getInt(at + 0x58);
            require(row == expected.row() && classId == expected.kind().classId()
                    && placements.getInt(at + 0xc) == expected.uid().orElseThrow()
                    && parameter == PARAMETERS.get(index) && placements.getInt(at + 8) == 0
                    && placements.getFloat(at + 0x1c) == 1 && placements.getInt(at + 0x4c) == 0
                    && placements.getInt(at + 0x60) == 0, "Unexpected Rilgar Versa identity or flags at row " + row);
            var values = parameters(gameplay, parameter);
            require(values.remaining() == 64 && values.getInt(0) == (expected.kind() == Kind.SWING ? 1 : 0)
                    && values.getInt(0x1c) == -1 && values.getFloat(0x20) == 0
                    && values.getInt(0x30) == -1 && values.getInt(0x3c) == -1,
                    "Unsupported Rilgar Versa eligibility at row " + row);
            require(expected.matches(Rac1MobyPlacement.decode(PLACEMENTS.artLevel(), placements, row).sourcePose()),
                    "Unverified Rilgar Versa anchor at row " + row);
            index++;
        }
        require(index == PLACEMENTS.entries().size(), "Missing Rilgar Versa placement");
        return PLACEMENTS;
    }

    static void requireEdition(Rac1DiscRevision revision, String bakedDigest) throws AssetFormatException {
        var expected = switch (revision) {
            case NTSC_U_V1_00 -> "a0226a173625fe984499a950411b09a7680ad9985c8d01e0d82049ef3ca2aca9";
            case PAL_V2_00 -> "10576504f52732850b2ec61444078262263a07b6cc2902ad4505f475c303ecc1";
            default -> throw new AssetFormatException("Unsupported Rilgar sewer edition");
        };
        require(expected.equals(bakedDigest), "Unverified Rilgar sewer baked geometry");
    }

    static ByteBuffer parameters(ByteBuffer gameplay, int index) throws AssetFormatException {
        require(Rac1LevelBytes.fits(gameplay, 0, 36 * Integer.BYTES), "Missing Rilgar gameplay section table");
        int table = gameplay.getInt(0x54);
        int data = gameplay.getInt(0x58);
        int end = gameplay.limit();
        for (int field = 0; field < 36 * Integer.BYTES; field += Integer.BYTES) {
            int section = gameplay.getInt(field);
            if (section > data) end = Math.min(end, section);
        }
        long row = table + 8L * index;
        require(table > 0 && data < end && index >= 0 && row + 8 <= data, "Invalid Rilgar parameter index");
        int offset = gameplay.getInt((int) row);
        int size = gameplay.getInt((int) row + 4);
        long start = (long) data + offset;
        require(offset >= 0 && size >= 0 && start + size <= end, "Invalid Rilgar parameter extent");
        return slice(gameplay, (int) start, size);
    }
}
