package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.slice;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.swingshot.AuthoredVersaTargets;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotTarget.Kind;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Data;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Slice;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCollisionProfile;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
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
        var source = Rac1LevelReader.select(PLACEMENTS.artLevel().number(), Slice.SERVER_COLLISION, lease);
        return prepareTargets(source, PLACEMENTS.profile(), baked).value();
    }

    /** Shared-loader seam for District collision preparation on either side. */
    public static Data<AuthoredVersaTargets> prepareTargets(Rac1LevelReader.Source source,
            OriginalCollisionProfile profile, Rac1StaticCollision.Result baked)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        require(profile == PLACEMENTS.profile() && source.level() == PLACEMENTS.artLevel()
                && (source.slice() == Slice.SERVER_COLLISION || source.slice() == Slice.CLIENT_COLLISION),
                "Rilgar sewer targets require District collision preparation");
        requireEdition(source.lease().revision(), baked.geometrySha256());
        require(baked.solidBounds().filter(profile.footprint()::contains).isPresent(),
                "Rilgar sewer baked geometry is outside the District footprint");
        var result = targets(source.gameplay());
        source.lease().checkValid();
        return result;
    }

    static Data<AuthoredVersaTargets> targets(Rac1Gameplay gameplay) throws AssetFormatException {
        // The general decoder checks the 64-byte layout and both -1 gates. Keep the existing
        // District census exact until there is evidence to enroll a different set of anchors.
        var result = Rac1VersaTargets.discover(gameplay, PLACEMENTS, Rac1VersaTargets.GateEvidence.NONE);
        require(result.value().entries().equals(PLACEMENTS.entries())
                && result.coverage().size() == PLACEMENTS.entries().size(),
                "Unverified Rilgar Versa census: " + result.coverage());
        for (int index = 0; index < PLACEMENTS.entries().size(); index++) {
            var moby = gameplay.mobys().get(PLACEMENTS.entries().get(index).row());
            require(moby.parameterIndex() == PARAMETERS.get(index) && moby.scale() == 1,
                    "Unexpected Rilgar Versa parameter index or scale at row " + moby.row());
        }
        // Prepared collision and presentation both use the canonical District catalog.
        return new Data<>(PLACEMENTS, result.coverage());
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
