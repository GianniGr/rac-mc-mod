package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.fits;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.slice;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableLayout;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Level 03 gameplay section 0x74: three open, downhill, two-point grind paths. */
public final class KerwanCableMedia {
    private static final int POINTER = 0x74;
    private static final int ROWS = 3;
    private static final int HEADER = 16;
    private static final int RECORD = 32;
    private static final int OFFSETS = HEADER + ROWS * RECORD;
    private static final int SPLINE = HEADER + 2 * 16;

    private KerwanCableMedia() {}

    public static List<KerwanCableLayout.Route> prepare(OriginalCollisionProfile profile,
            Rac1StaticCollision.Result collision, Rac1MediaLease lease) throws Exception {
        if (profile != KerwanLevel.ORIGINAL_COLLISION) return List.of();
        var gameplay = Rac1LevelMedia.read(lease, Rac1ArtLevel.KERWAN).gameplay();
        require(fits(gameplay, POINTER, 4), "Missing Kerwan cable table pointer");
        int section = gameplay.getInt(POINTER);
        require(section > 0 && fits(gameplay, section, OFFSETS + ROWS * 4)
                && gameplay.getInt(section) == ROWS, "Unexpected Kerwan cable table");
        int relative = gameplay.getInt(section + 4);
        int bytes = gameplay.getInt(section + 8);
        require(relative >= OFFSETS + ROWS * 4 && fits(gameplay, (long) section + relative, bytes),
                "Invalid Kerwan cable table range");
        var splines = slice(gameplay, section + relative, bytes);
        var routes = new ArrayList<KerwanCableLayout.Route>(ROWS);
        for (int id = 0; id < ROWS; id++) {
            int record = section + HEADER + id * RECORD;
            int spline = gameplay.getInt(section + OFFSETS + id * 4);
            require(gameplay.getInt(record + 16) == 0 && fits(splines, spline, SPLINE)
                    && splines.getInt(spline) == 2, "Invalid open Kerwan cable spline");
            Vec3 from = point(splines, spline + HEADER);
            Vec3 to = point(splines, spline + HEADER + 16);
            Vec3 center = point(gameplay, record);
            double radius = gameplay.getFloat(record + 12) * KerwanLevel.BLOCKS_PER_SOURCE_UNIT;
            require(radius > 0 && radius < 128, "Invalid Kerwan cable contact sphere");
            routes.add(KerwanCableLayout.fit(profile, collision.mesh(), id, from, to, center, radius));
        }
        lease.checkValid();
        return List.copyOf(routes);
    }

    private static Vec3 point(ByteBuffer data, int index) throws AssetFormatException {
        var source = new Vec3(data.getFloat(index), data.getFloat(index + 4), data.getFloat(index + 8));
        require(Rac1CollisionProfile.Transform.bounded(source), "Invalid Kerwan cable position");
        return KerwanLevel.sourceToWorld(source.x, source.y, source.z);
    }
}
