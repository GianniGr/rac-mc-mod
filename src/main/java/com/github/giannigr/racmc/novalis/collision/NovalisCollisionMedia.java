package com.github.giannigr.racmc.novalis.collision;

import com.github.giannigr.racmc.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.asset.level.NovalisWaterworksMedia;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.collision.OriginalCollisionProfile;
import com.github.giannigr.racmc.collision.TriangleMesh;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import com.github.giannigr.racmc.novalis.terrain.NovalisExteriorProfile;
import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import net.minecraft.Util;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

public final class NovalisCollisionMedia {
    public static final long LOAD_TIMEOUT_SECONDS = 90;
    public record Prepared(OriginalCollisionProfile profile, NovalisCollisionIdentity identity,
                           Rac1StaticCollision.Result collision, NovalisWaterworksMedia.Ready waterworks) {
        public TriangleMesh mesh() {
            return collision.mesh();
        }

        public void attach(Level level) {
            LevelTriangleMeshes.register(level, mesh());
            NovalisExteriorProfile.attach(level, profile, collision, waterworks);
        }
    }

    @FunctionalInterface
    public interface Source {
        Rac1MediaLease lease() throws IOException;
    }

    private NovalisCollisionMedia() {}

    public static Prepared load(Source source) throws Exception {
        var profile = OriginalCollisionProfiles.NOVALIS;
        return load(source, java.util.List.of(profile)).get(profile.level());
    }

    public static Map<ResourceKey<Level>, Prepared> loadMatching(Source source,
            Map<ResourceKey<Level>, NovalisCollisionIdentity> expected) throws Exception {
        var profiles = new java.util.ArrayList<OriginalCollisionProfile>();
        for (var entry : expected.entrySet()) profiles.add(requireProfile(entry.getKey(), entry.getValue()));
        var prepared = load(source, profiles);
        for (var entry : expected.entrySet()) {
            if (!entry.getValue().equals(prepared.get(entry.getKey()).identity())) {
                throw new IOException("Verified local collision does not match the requested identity");
            }
        }
        return prepared;
    }

    static OriginalCollisionProfile requireProfile(ResourceKey<Level> level, NovalisCollisionIdentity identity)
            throws IOException {
        for (var profile : OriginalCollisionProfiles.ALL) {
            if (profile.level().equals(level) && profile.version() == identity.profile()
                    && profile.digests().contains(identity.digest())) return profile;
        }
        throw new IOException("Unsupported original collision identity for " + level.location());
    }

    private static Map<ResourceKey<Level>, Prepared> load(Source source, Collection<OriginalCollisionProfile> profiles)
            throws Exception {
        if (profiles.isEmpty()) return Map.of();
        Map<ResourceKey<Level>, Prepared> prepared = new LinkedHashMap<>();
        try (var lease = source.lease()) {
            if (lease == null) return Map.of(); // No current integrated selection; saved original worlds still require a match.
            for (var profile : profiles) {
                var collision = profile.loader().load(lease);
                var digest = collision.geometrySha256();
                if (!profile.digests().contains(digest)
                        || collision.solidBounds().filter(profile.footprint()::contains).isEmpty()) {
                    throw new IOException("Verified collision is not supported for " + profile.level().location());
                }
                var identity = new NovalisCollisionIdentity(profile.version(), digest);
                prepared.put(profile.level(), new Prepared(profile, identity, collision, NovalisExteriorProfile.prepare(profile, lease)));
            }
            lease.checkValid();
        }
        return Map.copyOf(prepared);
    }

    static Map<ResourceKey<Level>, Prepared> await(Source source, Collection<OriginalCollisionProfile> profiles)
            throws Exception {
        var load = Util.backgroundExecutor().submit(() -> load(source, profiles));
        try {
            return load.get(LOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } finally {
            load.cancel(true);
        }
    }
}
