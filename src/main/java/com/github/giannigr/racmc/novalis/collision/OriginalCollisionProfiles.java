package com.github.giannigr.racmc.novalis.collision;

import com.github.giannigr.racmc.aridia.AridiaLevel;
import com.github.giannigr.racmc.collision.OriginalCollisionProfile;
import com.github.giannigr.racmc.novalis.NovalisRoomTerrainGenerator;
import com.github.giannigr.racmc.novalis.terrain.NovalisExteriorProfile;
import java.util.List;

final class OriginalCollisionProfiles {
    static final OriginalCollisionProfile NOVALIS = NovalisExteriorProfile.LEGACY;

    // Include every supported version, most recent first for each dimension.
    static final List<OriginalCollisionProfile> ALL =
            List.of(NovalisExteriorProfile.MARKERS_ONLY, NOVALIS, NovalisRoomTerrainGenerator.ORIGINAL,
                    AridiaLevel.ORIGINAL_COLLISION);

    private OriginalCollisionProfiles() {}
}
