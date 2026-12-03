package com.github.giannigr.racmc.asset.level;

import static com.github.giannigr.racmc.asset.level.Rac1LevelBytes.require;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.disc.DiscFormatException;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import com.github.giannigr.racmc.wad.WadFormatException;
import java.io.IOException;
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
        var placements = Rac1LevelDecode.table(media.gameplay(), 0x44, profile.mobys(), Rac1LevelMobys.STRIDE);
        var result = new ArrayList<Rac1MobyPlacement>(rows.size());
        for (int row : rows) {
            int at = row * Rac1LevelMobys.STRIDE;
            require(placements.getInt(at) == Rac1LevelMobys.STRIDE, "invalid MOBY placement stride");
            double scale = placements.getFloat(at + 0x1c);
            double x = placements.getFloat(at + 0x30), y = placements.getFloat(at + 0x34);
            double z = placements.getFloat(at + 0x38);
            double ax = placements.getFloat(at + 0x3c), ay = placements.getFloat(at + 0x40);
            double az = placements.getFloat(at + 0x44);
            int mode = placements.getInt(at + 0x60);
            require(scale > 0 && scale <= 16 && Double.isFinite(x) && Double.isFinite(y)
                    && Double.isFinite(z) && Double.isFinite(ax) && Double.isFinite(ay)
                    && Double.isFinite(az) && (mode & 0x100) == 0, "unsupported MOBY placement transform");
            var pose = Rac1LevelMobys.affine(x, y, z, ax, ay, az, scale, (mode & 0x8000) == 0 ? scale : -scale);
            result.add(new Rac1MobyPlacement(level, row, placements.getInt(at + 0x18),
                    placements.getInt(at + 8), pose));
        }
        lease.checkValid();
        return List.copyOf(result);
    }

    public Vec3 worldAnchor(Rac1CollisionProfile.Transform profile) {
        return profile.sourceToWorld(sourcePose.x(), sourcePose.y(), sourcePose.z());
    }
}
