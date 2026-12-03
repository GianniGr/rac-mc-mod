package com.github.giannigr.racmc.novalis.terrain;

import com.github.giannigr.racmc.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.asset.level.NovalisWaterworksMedia;
import com.github.giannigr.racmc.collision.OriginalCollisionProfile;
import com.github.giannigr.racmc.collision.OriginalCollisionProfile.Footprint;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import com.github.giannigr.racmc.novalis.waterworks.WaterworksSlide;
import com.github.giannigr.racmc.novalis.waterworks.WaterworksStones;
import java.util.Set;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/** Generation and water behavior for existing and newly admitted Novalis exteriors. */
public final class NovalisExteriorProfile {
    private static final Footprint FOOTPRINT = new Footprint(-8, 8, -13, 5, 16, 144);
    private static final Set<String> DIGESTS =
            Set.of("27da02a2ddcbb41775aa544a412737cdf5742aa30af55a3d89fecdd5d285374e");
    public static final OriginalCollisionProfile LEGACY = profile(1);
    public static final OriginalCollisionProfile MARKERS_ONLY = profile(2);

    private NovalisExteriorProfile() {}

    private static OriginalCollisionProfile profile(int version) {
        return new OriginalCollisionProfile(NovalisLevel.LEVEL, version, FOOTPRINT, DIGESTS,
                NovalisLevel.SOURCE_LEVEL_ID, NovalisLevel.EXTERIOR_COLLISION);
    }

    public static @Nullable NovalisWaterworksMedia.Ready prepare(OriginalCollisionProfile profile, Rac1MediaLease lease) throws Exception {
        return profile == MARKERS_ONLY ? NovalisWaterworksMedia.read(lease) : null;
    }

    public static void attach(Level level, OriginalCollisionProfile profile, Rac1StaticCollision.Result collision,
                              @Nullable NovalisWaterworksMedia.Ready waterworks) {
        if (profile == MARKERS_ONLY) {
            NovalisExteriorWater.attach(level, new NovalisWaterVolume(collision));
            var ready = java.util.Objects.requireNonNull(waterworks);
            WaterworksSlide.attach(level, collision, ready.route());
            WaterworksStones.attach(level, ready.stones());
        }
    }
}
