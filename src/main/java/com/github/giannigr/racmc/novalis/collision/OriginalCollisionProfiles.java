package com.github.giannigr.racmc.novalis.collision;

import com.github.giannigr.racmc.collision.OriginalCollisionProfile;
import com.github.giannigr.racmc.collision.OriginalCollisionProfile.Footprint;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.novalis.NovalisRoomTerrainGenerator;
import java.util.List;
import java.util.Set;

final class OriginalCollisionProfiles {
    static final OriginalCollisionProfile NOVALIS = new OriginalCollisionProfile(NovalisLevel.LEVEL, 1,
            new Footprint(-8, 8, -13, 5, 16, 144),
            Set.of("27da02a2ddcbb41775aa544a412737cdf5742aa30af55a3d89fecdd5d285374e"),
            NovalisLevel.SOURCE_LEVEL_ID, NovalisLevel.EXTERIOR_COLLISION);

    // Include every supported version, most recent first for each dimension.
    static final List<OriginalCollisionProfile> ALL = List.of(NOVALIS, NovalisRoomTerrainGenerator.ORIGINAL);

    private OriginalCollisionProfiles() {}
}
