package com.github.giannigr.racmc.novalis.collision;

import com.github.giannigr.racmc.aridia.AridiaLevel;
import com.github.giannigr.racmc.collision.OriginalCollisionProfile;
import com.github.giannigr.racmc.kerwan.KerwanLevel;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.novalis.NovalisRoomTerrainGenerator;
import com.github.giannigr.racmc.novalis.terrain.NovalisExteriorProfile;
import com.github.giannigr.racmc.rilgar.RilgarCollisionProfile;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/** Ordered common-side admission. Local media loaders stay on the individual profiles. */
final class OriginalCollisionProfiles {
    static final OriginalCollisionProfile NOVALIS = NovalisExteriorProfile.LEGACY;
    static final boolean CHAIRMAN_PREVIEW = Boolean.getBoolean("racmc.chairmanBridgePreview");

    // Include every supported version, newest first. The first entry sets fresh generation.
    static final Map<ResourceKey<Level>, List<OriginalCollisionProfile>> BY_LEVEL =
            index(List.of(NovalisExteriorProfile.CAVE_WALL, NovalisExteriorProfile.MARKERS_ONLY, NOVALIS,
                    NovalisRoomTerrainGenerator.ORIGINAL,
                    AridiaLevel.ORIGINAL_COLLISION, KerwanLevel.ORIGINAL_COLLISION, KerwanLevel.BAKED_COLLISION,
                    RilgarCollisionProfile.DISTRICT, RilgarCollisionProfile.ORIGINAL));

    private OriginalCollisionProfiles() {}

    static OriginalCollisionProfile require(ResourceKey<Level> level, NovalisCollisionIdentity identity)
            throws IOException {
        var bridge = NovalisExteriorProfile.CHAIRMAN_BRIDGE;
        if (CHAIRMAN_PREVIEW && level.equals(NovalisLevel.LEVEL) && identity.profile() == bridge.version()
                && bridge.digests().contains(identity.digest())) return bridge;
        for (var profile : BY_LEVEL.getOrDefault(level, List.of())) {
            if (profile.version() == identity.profile() && profile.digests().contains(identity.digest())) return profile;
        }
        throw new IOException("Unsupported original collision identity for " + level.location());
    }

    private static Map<ResourceKey<Level>, List<OriginalCollisionProfile>> index(List<OriginalCollisionProfile> profiles) {
        Map<ResourceKey<Level>, List<OriginalCollisionProfile>> byLevel = new LinkedHashMap<>();
        for (var profile : profiles) {
            var versions = byLevel.computeIfAbsent(profile.level(), ignored -> new ArrayList<>());
            if (!versions.isEmpty() && versions.getLast().version() <= profile.version()) {
                throw new IllegalArgumentException("Collision versions must descend for " + profile.level().location());
            }
            versions.add(profile);
        }
        byLevel.replaceAll((level, versions) -> List.copyOf(versions));
        return Collections.unmodifiableMap(byLevel);
    }
}
