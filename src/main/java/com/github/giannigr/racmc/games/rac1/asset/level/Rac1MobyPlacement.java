package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Authored row metadata only. Reading a row neither enrolls it nor creates world content. */
public record Rac1MobyPlacement(Rac1ArtLevel level, int row, int classId, int visitFlags,
                               Rac1LevelArt.Transform sourcePose) {
    public static List<Rac1MobyPlacement> read(Rac1MediaLease lease, Rac1ArtLevel level, List<Integer> rows)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        require(rows != null && !rows.isEmpty() && rows.size() <= 64, "invalid placement request size");
        rows = List.copyOf(rows);
        var profile = Rac1LevelProfile.of(level);
        for (int row : rows) require(row >= 0 && row < profile.mobys(), "MOBY row outside the table");
        var media = Rac1LevelMedia.read(lease, level);
        var placements = table(media);
        var result = new ArrayList<Rac1MobyPlacement>(rows.size());
        for (int row : rows) {
            result.add(decode(level, placements, row));
        }
        lease.checkValid();
        return List.copyOf(result);
    }

    /** Bounded view for bulk readers that also interpret level-specific placement fields. */
    public static ByteBuffer table(Rac1LevelMedia source) throws AssetFormatException {
        return Rac1LevelDecode.table(source.gameplay(), 0x44, source.profile().mobys(), Rac1LevelMobys.STRIDE);
    }

    static int classId(ByteBuffer placements, int row) throws AssetFormatException {
        long start = (long) row * Rac1LevelMobys.STRIDE;
        require(Rac1LevelBytes.fits(placements, start, Rac1LevelMobys.STRIDE)
                && placements.getInt((int) start) == Rac1LevelMobys.STRIDE, "invalid MOBY placement stride");
        return placements.getInt((int) start + 0x18);
    }

    static Rac1MobyPlacement decode(Rac1ArtLevel level, ByteBuffer placements, int row) throws AssetFormatException {
        int clazz = classId(placements, row);
        int at = row * Rac1LevelMobys.STRIDE;
        return new Rac1MobyPlacement(level, row, clazz, placements.getInt(at + 8),
                Rac1LevelMobys.transform(placements, at));
    }

    public Vec3 worldAnchor(Rac1CollisionProfile.Transform profile) {
        return profile.sourceToWorld(sourcePose.x(), sourcePose.y(), sourcePose.z());
    }
}
