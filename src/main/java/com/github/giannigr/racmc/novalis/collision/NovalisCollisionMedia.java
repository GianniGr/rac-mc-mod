package com.github.giannigr.racmc.novalis.collision;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.asset.level.KerwanCableMedia;
import com.github.giannigr.racmc.asset.level.NovalisCaveWallMedia;
import com.github.giannigr.racmc.asset.level.NovalisChairmanBridgeMedia;
import com.github.giannigr.racmc.asset.level.NovalisWaterworksMedia;
import com.github.giannigr.racmc.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.asset.level.RilgarButtonGeometry;
import com.github.giannigr.racmc.asset.level.RilgarFloatMedia;
import com.github.giannigr.racmc.asset.level.RilgarLiftMedia;
import com.github.giannigr.racmc.asset.level.RilgarRacerMedia;
import com.github.giannigr.racmc.asset.level.RilgarSewerMedia;
import com.github.giannigr.racmc.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.collision.OriginalCollisionProfile;
import com.github.giannigr.racmc.collision.Rac1LedgeTraversal;
import com.github.giannigr.racmc.collision.TriangleMesh;
import com.github.giannigr.racmc.disc.DiscFormatException;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import com.github.giannigr.racmc.kerwan.KerwanCableLayout;
import com.github.giannigr.racmc.kerwan.KerwanCableTravel;
import com.github.giannigr.racmc.kerwan.KerwanWallJumpEnrollment;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import com.github.giannigr.racmc.novalis.mechanism.NovalisChairmanBridge;
import com.github.giannigr.racmc.novalis.terrain.NovalisExteriorProfile;
import com.github.giannigr.racmc.rilgar.RilgarCollisionProfile;
import com.github.giannigr.racmc.rilgar.lift.RilgarLiftDistrict;
import com.github.giannigr.racmc.rilgar.taxi.RilgarTaxiMedia;
import com.github.giannigr.racmc.swingshot.AuthoredVersaTargets;
import com.github.giannigr.racmc.swingshot.SwingshotTargets;
import com.github.giannigr.racmc.wad.WadFormatException;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import net.minecraft.Util;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

public final class NovalisCollisionMedia {
    public static final long LOAD_TIMEOUT_SECONDS = 90;
    public record Prepared(OriginalCollisionProfile profile, NovalisCollisionIdentity identity,
                           Rac1StaticCollision.Result collision, NovalisWaterworksMedia.Ready waterworks,
                           List<KerwanCableLayout.Route> cables,
                           List<RilgarLiftMedia.Definition> rilgarLifts,
                           @Nullable RilgarRacerMedia.Routes rilgarRacers,
                           @Nullable NovalisCaveWall.Geometry caveWall,
                           @Nullable NovalisChairmanBridgeMedia.Geometry chairmanBridge,
                           @Nullable AuthoredVersaTargets rilgarSewerTargets,
                           Optional<RilgarButtonGeometry.Prepared> rilgarButtons,
                           @Nullable RilgarTaxiMedia rilgarStandingTaxi,
                           @Nullable RilgarFloatMedia.Definition rilgarFloat) {
        public Prepared {
            cables = List.copyOf(cables);
            rilgarLifts = List.copyOf(rilgarLifts);
            boolean bridgeProfile = NovalisExteriorProfile.hasChairmanBridge(identity);
            if (bridgeProfile != (profile == NovalisExteriorProfile.CHAIRMAN_BRIDGE)
                    || bridgeProfile != (chairmanBridge != null)) {
                throw new IllegalArgumentException("Invalid Chairman bridge data for original collision profile");
            }
            if (NovalisExteriorProfile.hasCaveWall(profile) != (caveWall != null)) {
                throw new IllegalArgumentException("Invalid cave wall data for original collision profile");
            }
            if (rilgarSewerTargets != null && (profile != RilgarCollisionProfile.DISTRICT
                    || rilgarSewerTargets != RilgarSewerMedia.PLACEMENTS)) {
                throw new IllegalArgumentException("Invalid sewer targets for original collision profile");
            }
            if (rilgarFloat != null && (profile != RilgarCollisionProfile.DISTRICT
                    || rilgarFloat.baked() != collision.mesh())) {
                throw new IllegalArgumentException("Invalid row-1041 float for original collision profile");
            }
        }

        public Prepared(OriginalCollisionProfile profile, NovalisCollisionIdentity identity,
                        Rac1StaticCollision.Result collision, NovalisWaterworksMedia.Ready waterworks) {
            this(profile, identity, collision, waterworks, List.of());
        }

        public Prepared(OriginalCollisionProfile profile, NovalisCollisionIdentity identity,
                        Rac1StaticCollision.Result collision, NovalisWaterworksMedia.Ready waterworks,
                        List<KerwanCableLayout.Route> cables) {
            this(profile, identity, collision, waterworks, cables, List.of(),
                    null, null, null, null, Optional.empty(), null, null);
        }

        public TriangleMesh mesh() {
            return collision.mesh();
        }

        public void attach(Level level) {
            attach(level, false);
        }

        public void attach(Level level, boolean wallOpenedForClient) {
            attach(level, wallOpenedForClient, 0);
        }

        public void attach(Level level, boolean wallOpenedForClient, int bridgeTicks) {
            if (caveWall == null) LevelTriangleMeshes.register(level, mesh());
            else NovalisCaveWall.attach(level, identity, caveWall, wallOpenedForClient);
            RilgarCollisionProfile.attach(level, profile, mesh());
            if (profile == RilgarCollisionProfile.DISTRICT && level instanceof ServerLevel serverLevel) {
                RilgarLiftDistrict.attach(serverLevel, identity, rilgarLifts);
            }
            NovalisExteriorProfile.attach(level, profile, collision, waterworks);
            if (!cables.isEmpty()) KerwanCableTravel.attach(level, mesh(), cables);
            KerwanWallJumpEnrollment.attach(level, profile, identity, mesh());
            if (level instanceof ServerLevel serverLevel
                    && KerwanWallJumpEnrollment.matches(level.dimension(), profile, identity)) {
                Rac1LedgeTraversal.enroll(serverLevel, mesh(), identity, null, KerwanCableTravel::ownsTravel);
            }
            var targets = profile == RilgarCollisionProfile.DISTRICT
                    ? rilgarSewerTargets : AuthoredVersaTargets.forProfile(profile);
            if (targets != null) SwingshotTargets.attach(level, mesh(), targets);
            if (chairmanBridge != null) NovalisChairmanBridge.attach(level, identity, chairmanBridge, bridgeTicks);
        }
    }

    @FunctionalInterface
    public interface Source {
        Rac1MediaLease lease() throws IOException;
    }

    private NovalisCollisionMedia() {}

    public static Prepared load(Source source) throws Exception {
        var profile = OriginalCollisionProfiles.NOVALIS;
        return load(source, List.of(profile), false).get(profile.level());
    }

    public static Map<ResourceKey<Level>, Prepared> loadMatching(Source source,
            Map<ResourceKey<Level>, NovalisCollisionIdentity> expected) throws Exception {
        var profiles = new java.util.ArrayList<OriginalCollisionProfile>();
        for (var entry : expected.entrySet()) profiles.add(OriginalCollisionProfiles.require(entry.getKey(), entry.getValue()));
        var prepared = load(source, profiles, false);
        for (var entry : expected.entrySet()) {
            var local = prepared.get(entry.getKey());
            if (local == null || !entry.getValue().equals(local.identity())) {
                throw new IOException("Verified local collision does not match the requested identity");
            }
        }
        return prepared;
    }

    public static String stoneTopDigest(Map<ResourceKey<Level>, Prepared> prepared) {
        var novalis = prepared.get(NovalisLevel.LEVEL);
        return novalis == null || novalis.waterworks() == null ? "" : novalis.waterworks().stoneTopDigest();
    }

    public static void requireMatchingStoneTop(String local, String offered) throws IOException {
        if (!local.equals(offered)) throw new IOException("Verified Waterworks stone collision does not match the server");
    }

    private static Map<ResourceKey<Level>, Prepared> load(Source source, Collection<OriginalCollisionProfile> profiles,
            boolean includeRaceSimulation) throws Exception {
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
                var caveWall = prepareCaveWall(profile,
                        () -> NovalisCaveWall.Geometry.prepare(collision.mesh(), NovalisCaveWallMedia.read(lease)));
                var bridge = NovalisExteriorProfile.hasChairmanBridge(identity) ? NovalisChairmanBridgeMedia.read(lease) : null;
                prepared.put(profile.level(), new Prepared(profile, identity, collision,
                        NovalisExteriorProfile.prepare(profile, identity, lease),
                        KerwanCableMedia.prepare(profile, collision, lease),
                        RilgarCollisionProfile.prepareLifts(profile, collision, lease),
                         includeRaceSimulation ? prepareRacers(profile, lease) : null, caveWall, bridge,
                         prepareSewerTargets(profile, collision, lease),
                         prepareRilgarButtons(profile, collision, lease),
                         prepareStandingTaxi(profile, collision, lease),
                         prepareFloat(profile, collision, lease)));
            }
            lease.checkValid();
        }
        return Map.copyOf(prepared);
    }

    private static Optional<RilgarButtonGeometry.Prepared> prepareRilgarButtons(OriginalCollisionProfile profile,
            Rac1StaticCollision.Result collision, Rac1MediaLease lease) {
        if (profile != RilgarCollisionProfile.DISTRICT) return Optional.empty();
        try {
            return RilgarButtonGeometry.prepare(lease, collision);
        } catch (Exception failure) {
            // Button compatibility is independent of the already verified Original terrain.
            LogUtils.getLogger().warn("Original Rilgar floor-button geometry unavailable", failure);
            return Optional.empty();
        }
    }

    private static @Nullable RilgarTaxiMedia prepareStandingTaxi(OriginalCollisionProfile profile,
            Rac1StaticCollision.Result collision, Rac1MediaLease lease) {
        if (profile != RilgarCollisionProfile.DISTRICT) return null;
        try {
            return RilgarTaxiMedia.prepare(lease, collision);
        } catch (AssetFormatException | DiscFormatException | WadFormatException | IOException failure) {
            LogUtils.getLogger().warn("Standing Rilgar taxi hull or rails could not be verified; seated service remains available",
                    failure);
            return null;
        }
    }

    private static @Nullable RilgarFloatMedia.Definition prepareFloat(OriginalCollisionProfile profile,
            Rac1StaticCollision.Result collision, Rac1MediaLease lease) {
        if (profile != RilgarCollisionProfile.DISTRICT) return null;
        try {
            return RilgarFloatMedia.prepare(lease, collision);
        } catch (AssetFormatException | DiscFormatException | WadFormatException | IOException failure) {
            LogUtils.getLogger().warn("Original Rilgar row-1041 float geometry could not be verified", failure);
            return null;
        }
    }

    private static @Nullable RilgarRacerMedia.Routes prepareRacers(OriginalCollisionProfile profile,
            Rac1MediaLease lease) throws IOException {
        if (profile != RilgarCollisionProfile.ORIGINAL && profile != RilgarCollisionProfile.DISTRICT) return null;
        try {
            return RilgarRacerMedia.load(lease);
        } catch (AssetFormatException | DiscFormatException | WadFormatException failure) {
            // Race-only incompatibility leaves the world in Original mode, with race admission disabled.
            LogUtils.getLogger().warn("Original Rilgar race routes could not be verified");
            return null;
        }
    }

    private static @Nullable AuthoredVersaTargets prepareSewerTargets(OriginalCollisionProfile profile,
            Rac1StaticCollision.Result collision, Rac1MediaLease lease) throws IOException {
        if (profile != RilgarCollisionProfile.DISTRICT) return null;
        try {
            return RilgarSewerMedia.prepareTargets(lease, collision);
        } catch (AssetFormatException | DiscFormatException | WadFormatException failure) {
            LogUtils.getLogger().warn("Original Rilgar sewer targets could not be verified", failure);
            return null;
        }
    }

    static NovalisCaveWall.Geometry prepareCaveWall(OriginalCollisionProfile profile,
            Callable<NovalisCaveWall.Geometry> load) throws Exception {
        // Earlier saved identities never depended on this media section.
        if (!NovalisExteriorProfile.hasCaveWall(profile)) return null;
        var wall = load.call();
        if (wall == null) throw new IOException("Verified Novalis cave wall geometry is missing");
        return wall;
    }

    static Map<ResourceKey<Level>, Prepared> await(Source source, Collection<OriginalCollisionProfile> profiles)
            throws Exception {
        var load = Util.backgroundExecutor().submit(() -> load(source, profiles, true));
        try {
            return load.get(LOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } finally {
            load.cancel(true);
        }
    }
}
