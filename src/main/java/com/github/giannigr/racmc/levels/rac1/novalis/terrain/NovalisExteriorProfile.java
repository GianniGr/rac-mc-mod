package com.github.giannigr.racmc.levels.rac1.novalis.terrain;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.games.rac1.asset.level.NovalisWaterworksMedia;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile.Footprint;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksSlide;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStones;
import java.io.IOException;
import java.util.Set;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/** Generation and water behavior for existing and newly admitted Novalis exteriors. */
public final class NovalisExteriorProfile {
    private static final Footprint FOOTPRINT = new Footprint(-8, 8, -13, 5, 16, 144);
    private static final String GEOMETRY_DIGEST = "27da02a2ddcbb41775aa544a412737cdf5742aa30af55a3d89fecdd5d285374e";
    public static final OriginalCollisionProfile LEGACY = profile(1);
    public static final OriginalCollisionProfile MARKERS_ONLY = profile(2);
    public static final OriginalCollisionProfile CAVE_WALL = profile(3);
    // Adds the class-746 bridge at its checked lowered endpoint.
    public static final OriginalCollisionProfile CHAIRMAN_BRIDGE = profile(4);

    private NovalisExteriorProfile() {}

    private static OriginalCollisionProfile profile(int version) {
        return new OriginalCollisionProfile(NovalisLevel.LEVEL, version, FOOTPRINT, Set.of(GEOMETRY_DIGEST),
                NovalisLevel.SOURCE_LEVEL_ID, NovalisLevel.EXTERIOR_COLLISION);
    }

    public static boolean usesTravelMarkersOnly(OriginalCollisionProfile profile) {
        return profile == MARKERS_ONLY || hasCaveWall(profile);
    }

    public static boolean hasCaveWall(OriginalCollisionProfile profile) {
        return profile == CAVE_WALL || profile == CHAIRMAN_BRIDGE;
    }

    public static boolean hasCaveWall(@Nullable NovalisCollisionIdentity identity) {
        return matches(CAVE_WALL, identity) || hasChairmanBridge(identity);
    }

    public static boolean hasChairmanBridge(@Nullable NovalisCollisionIdentity identity) {
        return matches(CHAIRMAN_BRIDGE, identity);
    }

    private static boolean matches(OriginalCollisionProfile profile, @Nullable NovalisCollisionIdentity identity) {
        return identity != null && identity.profile() == profile.version() && profile.digests().contains(identity.digest());
    }

    public static @Nullable NovalisWaterworksMedia.Ready prepare(OriginalCollisionProfile profile,
            NovalisCollisionIdentity identity, Rac1MediaLease lease) throws Exception {
        if (!usesTravelMarkersOnly(profile)) return null;
        if (identity.profile() != profile.version() || !GEOMETRY_DIGEST.equals(identity.digest())) {
            throw new IOException("Waterworks stone collision requires the reviewed Novalis geometry");
        }
        return NovalisWaterworksMedia.read(lease);
    }

    public static void attach(Level level, OriginalCollisionProfile profile, Rac1StaticCollision.Result collision,
                              @Nullable NovalisWaterworksMedia.Ready waterworks) {
        if (usesTravelMarkersOnly(profile)) {
            NovalisExteriorWater.attach(level, new NovalisWaterVolume(collision));
            var ready = java.util.Objects.requireNonNull(waterworks);
            WaterworksSlide.attach(level, collision, ready.route());
            WaterworksStones.attach(level, ready.stones(), ready.nativeTops());
        }
    }
}
