package com.github.giannigr.racmc.gameplay.collision.rac1;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldRoom;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisRoomTerrainGenerator;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCollisionProfile;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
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
    private static final String CHAIRMAN_OPTION = "racmc.chairmanBridgePreview";
    private static final boolean CHAIRMAN_FOR_FRESH_INTEGRATED =
            Boolean.parseBoolean(System.getProperty(CHAIRMAN_OPTION, "true"));
    static final boolean ALLOW_DEDICATED_CHAIRMAN = Boolean.getBoolean(CHAIRMAN_OPTION);

    // Include every supported version, newest first.
    static final Map<ResourceKey<Level>, List<OriginalCollisionProfile>> BY_LEVEL =
            index(List.of(NovalisExteriorProfile.CHAIRMAN_BRIDGE, NovalisExteriorProfile.CAVE_WALL,
                    NovalisExteriorProfile.MARKERS_ONLY, NOVALIS,
                    NovalisRoomTerrainGenerator.ORIGINAL,
                    AridiaLevel.ORIGINAL_COLLISION, KerwanLevel.ORIGINAL_COLLISION, KerwanLevel.BAKED_COLLISION,
                    RilgarCollisionProfile.DISTRICT, RilgarCollisionProfile.ORIGINAL));

    private static final Map<ResourceKey<Level>, Rac1ArtLevel> ARCHIVES = Map.of(
            NovalisLevel.LEVEL, Rac1ArtLevel.NOVALIS,
            NovalisGoldRoom.LEVEL, Rac1ArtLevel.NOVALIS,
            AridiaLevel.KEY, Rac1ArtLevel.ARIDIA,
            KerwanLevel.LEVEL, Rac1ArtLevel.KERWAN,
            RilgarRaceCourse.LEVEL, Rac1ArtLevel.RILGAR_RACE_COURSE);

    private OriginalCollisionProfiles() {}

    static LevelId archive(OriginalCollisionProfile profile) {
        return LevelId.rac1(ARCHIVES.get(profile.level()));
    }

    static OriginalCollisionProfile freshProfile(ResourceKey<Level> level, boolean integrated) {
        if (level.equals(NovalisLevel.LEVEL) && (!integrated || !CHAIRMAN_FOR_FRESH_INTEGRATED)) {
            return NovalisExteriorProfile.CAVE_WALL;
        }
        return BY_LEVEL.get(level).getFirst();
    }

    static OriginalCollisionProfile require(ResourceKey<Level> level, NovalisCollisionIdentity identity)
            throws IOException {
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
