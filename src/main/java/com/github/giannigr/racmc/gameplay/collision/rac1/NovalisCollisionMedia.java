package com.github.giannigr.racmc.gameplay.collision.rac1;

import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltCoverage;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltCoverage.Assessment;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltCoverage.State;
import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.KerwanCableMedia;
import com.github.giannigr.racmc.games.rac1.asset.level.KerwanTowerMedia;
import com.github.giannigr.racmc.games.rac1.asset.level.NovalisCaveWallMedia;
import com.github.giannigr.racmc.games.rac1.asset.level.NovalisChairmanBridgeMedia;
import com.github.giannigr.racmc.games.rac1.asset.level.NovalisWaterworksMedia;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CollisionProfile.Transform;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1EncounterSources;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Moby;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Point;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1GoldBoltSource;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelReader;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LiftSources;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarButtonGeometry;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarFloatMedia;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarLiftMedia;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarRacerMedia;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarSewerMedia;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarTaxiDiscovery;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarTaxiDiscovery.ServiceId;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.Rac1ExplosiveHits;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.movers.platform.ControlledLiftInstall;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Coverage;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Data;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.loading.LevelLoader.MediaMatch;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Slice;
import com.github.giannigr.racmc.levels.loading.LevelLoader.SourceIdentity;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableLayout;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCablePose;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableTravel;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanTowerPreview;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldRoom;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionNetwork.Movers;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisChairmanBridge;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisCrankSourceFit;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import com.github.giannigr.racmc.gameplay.traversal.walljump.WallJumpRoutes;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCollisionProfile;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import com.github.giannigr.racmc.levels.rac1.rilgar.lift.RilgarLiftDistrict;
import com.github.giannigr.racmc.levels.rac1.rilgar.taxi.RilgarTaxiMedia;
import com.github.giannigr.racmc.levels.rac1.rilgar.taxi.RilgarTaxiServices;
import com.github.giannigr.racmc.gameplay.swingshot.AuthoredVersaTargets;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotTargets;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import net.minecraft.Util;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

public final class NovalisCollisionMedia {
    public static final long LOAD_TIMEOUT_SECONDS = 90;
    private static final int TAXI_DISCOVERY_REPORT_LIMIT = 16;
    private static final int CRANK_DISCOVERY_REPORT_LIMIT = 16;
    private static final int GOLD_BOLT_DISCOVERY_REPORT_LIMIT = 16;
    private static final String GRIND_SCOPE = "traversal/0x74";
    // Neither factory binding has an independently proven exact fit and equivalent authored controls.
    private static final List<ControlledLiftInstall.Approval> APPROVED_LIFTS = List.of();
    private static final RilgarTaxiDiscovery.Inputs UNVERIFIED_TAXI_VISIT = new RilgarTaxiDiscovery.Inputs() {
        @Override public Optional<Boolean> spawned(Moby placement) { return Optional.empty(); }
        @Override public Optional<Point> initializedPose(Moby placement) { return Optional.empty(); }
        @Override public OptionalInt missionByte(ServiceId service, int operand) { return OptionalInt.empty(); }
    };

    /** Static parity evidence tied to the source and retained with its prepared collision. */
    public static final class CrankEvidence {
        private final SourceIdentity source;
        private final NovalisCrankSourceFit.Staged staged;
        private final OriginalCollisionProfile profile;
        private final NovalisCollisionIdentity identity;
        private final Rac1StaticCollision.Result collision;

        private CrankEvidence(SourceIdentity source, NovalisCrankSourceFit.Staged staged,
                OriginalCollisionProfile profile, NovalisCollisionIdentity identity, Rac1StaticCollision.Result collision) {
            this.source = source;
            this.staged = staged;
            this.profile = profile;
            this.identity = identity;
            this.collision = collision;
        }

        public SourceIdentity source() { return source; }
        public NovalisCrankSourceFit.Staged staged() { return staged; }

        private boolean matches(OriginalCollisionProfile profile, NovalisCollisionIdentity identity,
                Rac1StaticCollision.Result collision) {
            return this.profile == profile && this.identity.equals(identity) && this.collision == collision;
        }
    }

    public record Prepared(OriginalCollisionProfile profile, NovalisCollisionIdentity identity,
                           Rac1StaticCollision.Result collision, NovalisWaterworksMedia.Ready waterworks,
                           List<KerwanCableLayout.Route> cables,
                           List<RilgarLiftMedia.Definition> rilgarLifts,
                           @Nullable RilgarRacerMedia.Routes rilgarRacers,
                           @Nullable Rac1ExplosiveHits.Geometry caveWall,
                           @Nullable NovalisChairmanBridgeMedia.Endpoint chairmanBridge,
                           @Nullable AuthoredVersaTargets rilgarSewerTargets,
                            Optional<RilgarButtonGeometry.Prepared> rilgarButtons,
                            @Nullable RilgarTaxiMedia rilgarStandingTaxi,
                            @Nullable RilgarFloatMedia.Definition rilgarFloat,
                               List<KerwanTowerMedia.Route> kerwanTower, ControlledLiftInstall.Staged controlledLifts,
                                Optional<CrankEvidence> cranks, List<Assessment> goldBolts, List<Coverage> coverage) {
        public Prepared {
            cables = List.copyOf(cables);
            rilgarLifts = List.copyOf(rilgarLifts);
            kerwanTower = List.copyOf(kerwanTower);
            goldBolts = List.copyOf(goldBolts);
            coverage = List.copyOf(coverage);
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
            if (!controlledLifts.matches(profile, identity, collision)) {
                throw new IllegalArgumentException("Controlled lifts do not match the prepared collision");
            }
            if (cranks.filter(evidence -> !evidence.matches(profile, identity, collision)).isPresent()) {
                throw new IllegalArgumentException("Crank evidence does not match the prepared collision");
            }
        }

        public Prepared(OriginalCollisionProfile profile, NovalisCollisionIdentity identity,
                Rac1StaticCollision.Result collision, NovalisWaterworksMedia.Ready waterworks,
                List<KerwanCableLayout.Route> cables, List<RilgarLiftMedia.Definition> rilgarLifts,
                @Nullable RilgarRacerMedia.Routes rilgarRacers, @Nullable Rac1ExplosiveHits.Geometry caveWall,
                @Nullable NovalisChairmanBridgeMedia.Endpoint chairmanBridge,
                @Nullable AuthoredVersaTargets rilgarSewerTargets, Optional<RilgarButtonGeometry.Prepared> rilgarButtons,
                @Nullable RilgarTaxiMedia rilgarStandingTaxi, @Nullable RilgarFloatMedia.Definition rilgarFloat,
                List<KerwanTowerMedia.Route> kerwanTower, ControlledLiftInstall.Staged controlledLifts,
                Optional<CrankEvidence> cranks, List<Coverage> coverage) {
            this(profile, identity, collision, waterworks, cables, rilgarLifts, rilgarRacers, caveWall, chairmanBridge,
                    rilgarSewerTargets, rilgarButtons, rilgarStandingTaxi, rilgarFloat, kerwanTower, controlledLifts,
                    cranks, List.of(), coverage);
        }

        public Prepared(OriginalCollisionProfile profile, NovalisCollisionIdentity identity,
                Rac1StaticCollision.Result collision, NovalisWaterworksMedia.Ready waterworks,
                List<KerwanCableLayout.Route> cables, List<RilgarLiftMedia.Definition> rilgarLifts,
                @Nullable RilgarRacerMedia.Routes rilgarRacers, @Nullable Rac1ExplosiveHits.Geometry caveWall,
                @Nullable NovalisChairmanBridgeMedia.Endpoint chairmanBridge,
                @Nullable AuthoredVersaTargets rilgarSewerTargets, Optional<RilgarButtonGeometry.Prepared> rilgarButtons,
                @Nullable RilgarTaxiMedia rilgarStandingTaxi, @Nullable RilgarFloatMedia.Definition rilgarFloat,
                List<KerwanTowerMedia.Route> kerwanTower, ControlledLiftInstall.Staged controlledLifts,
                List<Coverage> coverage) {
            this(profile, identity, collision, waterworks, cables, rilgarLifts, rilgarRacers, caveWall, chairmanBridge,
                    rilgarSewerTargets, rilgarButtons, rilgarStandingTaxi, rilgarFloat, kerwanTower, controlledLifts,
                    Optional.empty(), coverage);
        }

        public Prepared(OriginalCollisionProfile profile, NovalisCollisionIdentity identity,
                        Rac1StaticCollision.Result collision, NovalisWaterworksMedia.Ready waterworks) {
            this(profile, identity, collision, waterworks, List.of());
        }

        public Prepared(OriginalCollisionProfile profile, NovalisCollisionIdentity identity,
                        Rac1StaticCollision.Result collision, NovalisWaterworksMedia.Ready waterworks,
                        List<KerwanCableLayout.Route> cables) {
            this(profile, identity, collision, waterworks, cables, List.of(),
                    null, null, null, null, Optional.empty(), null, null, List.of(),
                    ControlledLiftInstall.Staged.EMPTY, Optional.empty(), List.of());
        }

        public TriangleMesh mesh() {
            return collision.mesh();
        }

        public void attach(Level level) {
            attach(level, false);
        }

        public void attach(Level level, boolean wallOpenedForClient) {
            attach(level, wallOpenedForClient, false);
        }

        public void attach(Level level, boolean wallOpenedForClient, boolean bridgeDeployedForClient) {
            attach(level, wallOpenedForClient, bridgeDeployedForClient, RilgarTaxiMedia.standingEnabled());
        }

        public void attach(Level level, boolean wallOpenedForClient, boolean bridgeDeployedForClient, boolean standingTaxi) {
            if (caveWall == null) LevelTriangleMeshes.register(level, mesh());
            else NovalisCaveWall.attach(level, identity, caveWall, wallOpenedForClient);
            RilgarCollisionProfile.attach(level, profile, mesh());
            if (rilgarStandingTaxi != null) rilgarStandingTaxi.attach(level, standingTaxi);
            if (profile == RilgarCollisionProfile.DISTRICT && level instanceof ServerLevel serverLevel) {
                RilgarLiftDistrict.attach(serverLevel, identity, rilgarLifts);
            }
            NovalisExteriorProfile.attach(level, profile, collision, waterworks);
            if (!cables.isEmpty()) KerwanCableTravel.attach(level, mesh(), cables);
            KerwanTowerPreview.attach(level, kerwanTower);
            WallJumpRoutes.attach(level, collision, player -> !cables.isEmpty()
                    && (player instanceof ServerPlayer server ? KerwanCableTravel.ownsTravel(server)
                            : KerwanCablePose.of(player) != KerwanCablePose.IDLE),
                    kerwanTower.stream().filter(route -> KerwanTowerMedia.isWallPanel(route.row()))
                            .map(route -> new WallJumpRoutes.Mover(route.row(), route.hull(), route.surfaceTypes()))
                            .toList());
            var targets = profile == RilgarCollisionProfile.DISTRICT
                    ? rilgarSewerTargets : AuthoredVersaTargets.forProfile(profile);
            if (targets != null) SwingshotTargets.attach(level, mesh(), targets);
            if (chairmanBridge != null) NovalisChairmanBridge.attach(level, identity, chairmanBridge, bridgeDeployedForClient);
            controlledLifts.attach(level);
        }
    }

    @FunctionalInterface
    public interface Source {
        Rac1MediaLease lease() throws IOException;
    }

    private NovalisCollisionMedia() {}

    public static Prepared load(Source source) throws Exception {
        var profile = OriginalCollisionProfiles.NOVALIS;
        return load(source, List.of(profile), Map.of(), Slice.SERVER_COLLISION, false, false, false).get(profile.level());
    }

    public static Map<ResourceKey<Level>, Prepared> loadMatching(Source source,
            Map<ResourceKey<Level>, NovalisCollisionIdentity> expected) throws Exception {
        return loadMatching(source, expected, Movers.NONE);
    }

    public static Map<ResourceKey<Level>, Prepared> loadMatching(Source source,
            Map<ResourceKey<Level>, NovalisCollisionIdentity> expected, Movers movers) throws Exception {
        var profiles = new java.util.ArrayList<OriginalCollisionProfile>();
        for (var entry : expected.entrySet()) profiles.add(OriginalCollisionProfiles.require(entry.getKey(), entry.getValue()));
        var prepared = load(source, profiles, expected, Slice.CLIENT_COLLISION,
                false, !movers.kerwanDigest().isEmpty(), movers.standingTaxi());
        if (!movers.equals(movers(prepared, movers.standingTaxi()))) {
            throw new IOException("Verified local mover geometry does not match the server");
        }
        return prepared;
    }

    static Movers movers(Map<ResourceKey<Level>, Prepared> prepared, boolean standingTaxi) {
        var kerwan = prepared.get(KerwanLevel.LEVEL);
        var rilgar = prepared.get(RilgarRaceCourse.LEVEL);
        return new Movers(standingTaxi && rilgar != null && rilgar.rilgarStandingTaxi() != null,
                kerwan == null ? "" : KerwanTowerMedia.digest(kerwan.kerwanTower()));
    }

    public static String stoneTopDigest(Map<ResourceKey<Level>, Prepared> prepared) {
        var novalis = prepared.get(NovalisLevel.LEVEL);
        return novalis == null || novalis.waterworks() == null ? "" : novalis.waterworks().stoneTopDigest();
    }

    public static void requireMatchingStoneTop(String local, String offered) throws IOException {
        if (!local.equals(offered)) throw new IOException("Verified Waterworks stone collision does not match the server");
    }

    private static Map<ResourceKey<Level>, Prepared> load(Source source, Collection<OriginalCollisionProfile> profiles,
            Map<ResourceKey<Level>, NovalisCollisionIdentity> expected, Slice slice,
            boolean includeRaceSimulation, boolean includeKerwanTower, boolean standingTaxiEnabled) throws Exception {
        if (profiles.isEmpty()) return Map.of();
        Map<ResourceKey<Level>, Prepared> prepared = new LinkedHashMap<>();
        try (var lease = source.lease()) {
            if (lease == null) {
                if (expected.values().stream().anyMatch(NovalisCollisionIdentity::original)) {
                    throw new IOException("Verified collision media is required for the requested identity");
                }
                return Map.of(); // Fresh integrated worlds may start native without a selection.
            }
            var match = new MediaMatch(Optional.empty(), lease.generation());
            for (var profile : profiles) {
                var identity = expected.getOrDefault(profile.level(), NovalisCollisionIdentity.NATIVE);
                var loaded = LevelLoader.loadLevel(OriginalCollisionProfiles.archive(profile), Game.RAC1, slice,
                        lease, match, () -> true,
                        level -> prepare(level, profile, identity, includeRaceSimulation, includeKerwanTower,
                                standingTaxiEnabled));
                prepared.put(profile.level(), loaded.data().value());
            }
            lease.checkValid();
        }
        return Map.copyOf(prepared);
    }

    /** Assemble the existing collision and gameplay adapters on the same staged source. */
    static Data<Prepared> prepare(Rac1LevelReader.Source source, OriginalCollisionProfile profile,
            NovalisCollisionIdentity expected, boolean includeRaceSimulation, boolean includeKerwanTower,
            boolean standingTaxiEnabled) throws Exception {
        var lease = source.lease();
        var collision = profile.loader().load(lease);
        var digest = collision.geometrySha256();
        if (!profile.digests().contains(digest)
                || collision.solidBounds().filter(profile.footprint()::contains).isEmpty()) {
            throw new IOException("Verified collision is not supported for " + profile.level().location());
        }
        var identity = new NovalisCollisionIdentity(profile.version(), digest);
        if (expected.original() && !expected.equals(identity)) {
            throw new IOException("Verified collision does not match the requested identity for " + profile.level().location());
        }
        var caveWall = prepareCaveWall(profile,
                () -> Rac1ExplosiveHits.Geometry.prepare(collision.mesh(), NovalisCaveWallMedia.read(lease)));
        var bridge = NovalisExteriorProfile.hasChairmanBridge(identity)
                ? NovalisChairmanBridgeMedia.readEndpoint(lease, collision, caveWall) : null;
        var rilgar = profile == RilgarCollisionProfile.DISTRICT
                ? prepareDistrictDiscovery(source, profile, collision) : Data.of(Optional.<AuthoredVersaTargets>empty());
        var standing = prepareStandingTaxi(profile, collision, lease);
        var coverage = new ArrayList<>(rilgar.coverage());
        // Kerwan's mandatory cable gate seeds the shared gameplay before optional source reads.
        var cables = KerwanCableMedia.prepareFromSource(profile, collision, source);
        coverage.addAll(prepareEncounterCoverage(source, profile));
        var lifts = prepareLifts(source, profile, identity, collision);
        coverage.addAll(lifts.coverage());
        var cranks = prepareCranks(source, profile, identity, collision);
        coverage.addAll(cranks.coverage());
        var goldBolts = prepareGoldBolts(source, profile, identity, collision);
        coverage.addAll(goldBolts.coverage());
        coverage.add(prepareGrindCoverage(source, !cables.isEmpty()));
        if (!cables.isEmpty()) {
            coverage.add(new Coverage("traversal/kerwan-cables", Support.PLAYABLE,
                    "Existing cable routes passed the exact fit and retain their runtime checks"));
        }
        if (profile == RilgarCollisionProfile.DISTRICT) {
            coverage.add(new Coverage("rilgar-taxi/legacy-seated", Support.PLAYABLE,
                    "Existing seated service retains its world and dock checks"));
            coverage.add(standingCoverage(standing != null, standingTaxiEnabled));
        }
        var prepared = new Prepared(profile, identity, collision,
                NovalisExteriorProfile.prepare(profile, identity, lease),
                cables,
                RilgarCollisionProfile.prepareLifts(profile, collision, lease),
                includeRaceSimulation ? prepareRacers(profile, lease) : null, caveWall, bridge,
                rilgar.value().orElse(null),
                Optional.empty(), // Door preparation stays dormant pending complete late-join admission.
                standing,
                prepareFloat(profile, collision, lease),
                includeKerwanTower ? prepareKerwanTower(profile, collision, lease) : List.of(),
                lifts.value(), cranks.value(), goldBolts.value(), coverage);
        return new Data<>(prepared, prepared.coverage());
    }

    private static Data<List<Assessment>> prepareGoldBolts(Rac1LevelReader.Source source,
            OriginalCollisionProfile profile, NovalisCollisionIdentity identity, Rac1StaticCollision.Result collision)
            throws IOException {
        if (source.slice() != Slice.SERVER_COLLISION) return Data.of(List.of());
        if (profile.level().equals(NovalisGoldRoom.LEVEL)) {
            return goldBoltsUnavailable("Gold Room source placement scope has not been verified");
        }
        var namespace = source.identity();
        if (!OriginalCollisionProfiles.BY_LEVEL.containsKey(profile.level())
                || !namespace.level().equals(OriginalCollisionProfiles.archive(profile))) {
            return goldBoltsUnavailable("Archive does not match the admitted collision profile");
        }
        Transform projection = switch (source.level()) {
            case NOVALIS -> NovalisLevel.EXTERIOR_COLLISION.transform();
            case ARIDIA -> AridiaLevel.COLLISION.transform();
            case KERWAN -> new Transform(KerwanLevel.SOURCE_ORIGIN, KerwanLevel.WORLD_ORIGIN,
                    KerwanLevel.BLOCKS_PER_SOURCE_UNIT, 0);
            case RILGAR_RACE_COURSE -> RilgarCollisionProfile.BAKED.transform();
        };
        if (projection.scale() != collision.blocksPerSourceUnit()) {
            return goldBoltsUnavailable("Source projection does not match the admitted collision scale");
        }
        return prepareOptional(() -> {
            var census = Rac1GoldBoltSource.census(source.gameplay(), namespace, profile, identity, projection);
            // Static source preparation has no independently fitted poses or current visit facts.
            var staged = Rac1GoldBoltCoverage.stage(census, List.of(), List.of());
            int total = staged.value().size();
            int reported = Math.min(total, GOLD_BOLT_DISCOVERY_REPORT_LIMIT);
            var report = new ArrayList<>(staged.coverage().subList(0, reported));
            var counts = new EnumMap<State, Integer>(State.class);
            staged.value().forEach(assessment -> counts.merge(assessment.state(), 1, Integer::sum));
            report.add(new Coverage("gold-bolt/class-1134", Support.UNRESOLVED,
                    "Source rows: " + total + "; states: " + counts + "; omitted from report: " + (total - reported)));
            return new Data<>(staged.value(), report);
        }, source.lease()::checkValid, goldBoltsUnavailable("Gold Bolt source could not be decoded"));
    }

    private static Data<List<Assessment>> goldBoltsUnavailable(String detail) {
        return new Data<>(List.of(), List.of(new Coverage("gold-bolt/class-1134", Support.UNRESOLVED, detail)));
    }

    private static Data<Optional<CrankEvidence>> prepareCranks(Rac1LevelReader.Source source,
            OriginalCollisionProfile profile, NovalisCollisionIdentity identity, Rac1StaticCollision.Result collision)
            throws IOException {
        if (source.slice() != Slice.SERVER_COLLISION || source.level() != Rac1ArtLevel.NOVALIS
                || !profile.level().equals(NovalisLevel.LEVEL)
                || !profile.footprint().equals(NovalisExteriorProfile.LEGACY.footprint())
                || collision.blocksPerSourceUnit() != NovalisLevel.BLOCKS_PER_SOURCE_UNIT) {
            return Data.of(Optional.empty());
        }
        return prepareOptional(() -> {
            var staged = NovalisCrankSourceFit.stage(source.gameplay());
            var report = staged.coverage();
            if (report.size() > CRANK_DISCOVERY_REPORT_LIMIT + 1) {
                var bounded = new ArrayList<>(report.subList(0, CRANK_DISCOVERY_REPORT_LIMIT));
                bounded.add(new Coverage("novalis-cranks/more", Support.UNRESOLVED,
                        (report.size() - CRANK_DISCOVERY_REPORT_LIMIT - 1) + " additional crank entries omitted"));
                bounded.add(report.getLast()); // Keep the summary of the admission limits.
                report = bounded;
            }
            var evidence = new CrankEvidence(source.identity(), staged.value(), profile, identity, collision);
            return new Data<>(Optional.of(evidence), report);
        }, source.lease()::checkValid, new Data<>(Optional.empty(), List.of(
                new Coverage("novalis-cranks/source", Support.UNRESOLVED, "Crank source could not be decoded"))));
    }

    private static Coverage prepareGrindCoverage(Rac1LevelReader.Source source, boolean haveFittedCables)
            throws IOException {
        return prepareOptional(() -> {
            var paths = source.grindPaths();
            if (paths.isEmpty()) {
                return new Coverage(GRIND_SCOPE, Support.UNRESOLVED, "Archive grind path pointer absent");
            }
            int count = paths.orElseThrow().paths().size();
            if (count == 0) {
                return new Coverage(GRIND_SCOPE, Support.SCENERY_ONLY, "Verified empty archive grind path table");
            }
            return new Coverage(GRIND_SCOPE, haveFittedCables ? Support.SCENERY_ONLY : Support.UNSUPPORTED,
                    "Verified archive grind paths: " + count + "; " + (haveFittedCables
                            ? "existing cable fit reported separately" : "no traversal binding admitted for this profile"));
        }, source.lease()::checkValid,
                new Coverage(GRIND_SCOPE, Support.UNRESOLVED, "Archive grind path source could not be decoded"));
    }

    private static Data<ControlledLiftInstall.Staged> prepareLifts(Rac1LevelReader.Source source,
            OriginalCollisionProfile profile, NovalisCollisionIdentity identity, Rac1StaticCollision.Result collision)
            throws IOException {
        var archive = LevelId.rac1(source.level());
        var layout = new ControlledLiftInstall.Layout(archive, liftTransform(source.level(), profile),
                collision.blocksPerSourceUnit());
        var lease = source.lease();
        return prepareLiftData(() -> {
            var scan = Rac1LiftSources.scan(source.gameplay(), new SourceNamespace(archive, lease.discKey()),
                    layout.area(profile.footprint()));
            return ControlledLiftInstall.stage(scan, layout, profile, identity, collision, APPROVED_LIFTS);
        }, lease::checkValid);
    }

    private static ControlledLiftInstall.SourceToWorld liftTransform(Rac1ArtLevel level, OriginalCollisionProfile profile) {
        return switch (level) {
            case NOVALIS -> profile.level().equals(NovalisGoldRoom.LEVEL)
                    ? NovalisGoldRoom.COLLISION_TRANSFORM::sourceToWorld
                    : NovalisLevel.EXTERIOR_COLLISION.transform()::sourceToWorld;
            case ARIDIA -> AridiaLevel.COLLISION.transform()::sourceToWorld;
            case KERWAN -> KerwanLevel::sourceToWorld;
            case RILGAR_RACE_COURSE -> RilgarCollisionProfile.BAKED.transform()::sourceToWorld;
        };
    }

    @FunctionalInterface
    interface VerifiedRead<T> {
        T read() throws AssetFormatException, DiscFormatException, WadFormatException, IOException;
    }

    @FunctionalInterface
    interface VerifyLease {
        void verify() throws IOException;
    }

    static Data<ControlledLiftInstall.Staged> prepareLiftData(VerifiedRead<ControlledLiftInstall.Staged> read,
            VerifyLease verify) throws IOException {
        return prepareOptional(() -> {
            var staged = read.read();
            return new Data<>(staged, staged.coverage());
        }, verify, new Data<>(ControlledLiftInstall.Staged.EMPTY, List.of(
                new Coverage("lifts/source", Support.UNRESOLVED, "AUTHORED_LIFT_SOURCE_UNAVAILABLE"))));
    }

    private static <T> T prepareOptional(VerifiedRead<T> read, VerifyLease verify, T unavailable) throws IOException {
        verify.verify();
        T result;
        try {
            result = read.read();
        } catch (InterruptedIOException cancelled) {
            throw cancelled;
        } catch (AssetFormatException | DiscFormatException | WadFormatException | IOException failure) {
            result = unavailable;
        }
        verify.verify();
        return result;
    }

    static List<Coverage> prepareEncounterCoverage(Rac1LevelReader.Source source, OriginalCollisionProfile profile)
            throws IOException {
        if (source.slice() != Slice.SERVER_COLLISION || source.level() != Rac1ArtLevel.NOVALIS
                || !profile.level().equals(NovalisLevel.LEVEL)) return List.of();
        var lease = source.lease();
        List<Coverage> report;
        try {
            report = Rac1EncounterSources.novalis(source.gameplay(),
                    new SourceNamespace(LevelId.rac1(source.level()), lease.discKey()));
        } catch (InterruptedIOException cancelled) {
            throw cancelled;
        } catch (AssetFormatException | DiscFormatException | WadFormatException | IOException failure) {
            report = List.of(new Coverage("novalis-encounters/source", Support.UNRESOLVED,
                    "Encounter source could not be read"));
        }
        lease.checkValid();
        return report;
    }

    private static Coverage standingCoverage(boolean verified, boolean enabled) {
        String scope = "rilgar-taxi/legacy-standing";
        if (!verified) return new Coverage(scope, Support.UNRESOLVED, "Existing standing hull or rails could not be verified");
        if (!enabled) return new Coverage(scope, Support.SCENERY_ONLY, "Existing hull and rails verified; standing gated off");
        return new Coverage(scope, Support.PLAYABLE, "Existing standing service retains its runtime checks");
    }

    private static Data<Optional<AuthoredVersaTargets>> prepareDistrictDiscovery(Rac1LevelReader.Source source,
            OriginalCollisionProfile profile, Rac1StaticCollision.Result collision) throws IOException {
        var coverage = new ArrayList<Coverage>();
        var sewer = Optional.<AuthoredVersaTargets>empty();
        try {
            var targets = RilgarSewerMedia.prepareTargets(source, profile, collision);
            sewer = Optional.of(targets.value());
            for (var item : targets.coverage()) {
                coverage.add(new Coverage("rilgar-sewer/" + item.scope(), item.support(), item.detail()));
            }
        } catch (AssetFormatException | DiscFormatException | WadFormatException failure) {
            source.lease().checkValid();
            coverage.add(new Coverage("rilgar-sewer/versa-targets", Support.UNRESOLVED,
                    "Exact District target catalog could not be verified"));
        }
        try {
            var taxis = RilgarTaxiServices.stage(source, profile, UNVERIFIED_TAXI_VISIT);
            var items = taxis.coverage();
            for (var item : items.subList(0, Math.min(items.size(), TAXI_DISCOVERY_REPORT_LIMIT))) {
                coverage.add(new Coverage("rilgar-taxi/" + item.scope(), item.support(), item.detail()));
            }
            if (items.size() > TAXI_DISCOVERY_REPORT_LIMIT) {
                coverage.add(new Coverage("rilgar-taxi/more", Support.UNRESOLVED,
                        (items.size() - TAXI_DISCOVERY_REPORT_LIMIT) + " additional discovery entries omitted"));
            }
        } catch (InterruptedIOException cancelled) {
            throw cancelled;
        } catch (AssetFormatException | DiscFormatException | WadFormatException | IOException failure) {
            source.lease().checkValid();
            coverage.add(new Coverage("rilgar-taxi/class-998", Support.UNRESOLVED,
                    "Authored taxi services could not be read"));
        }
        return new Data<>(sewer, coverage);
    }

    private static List<KerwanTowerMedia.Route> prepareKerwanTower(OriginalCollisionProfile profile,
            Rac1StaticCollision.Result collision, Rac1MediaLease lease) throws Exception {
        try {
            return KerwanTowerMedia.prepare(profile, collision, lease);
        } catch (InterruptedIOException cancelled) {
            throw cancelled;
        } catch (AssetFormatException | DiscFormatException | WadFormatException | IOException failure) {
            lease.checkValid();
            LogUtils.getLogger().warn("Kerwan preview platforms could not be verified.", failure);
            return List.of();
        }
    }

    private static @Nullable RilgarTaxiMedia prepareStandingTaxi(OriginalCollisionProfile profile,
            Rac1StaticCollision.Result collision, Rac1MediaLease lease) throws IOException {
        if (profile != RilgarCollisionProfile.DISTRICT) return null;
        try {
            return RilgarTaxiMedia.prepare(lease, collision);
        } catch (InterruptedIOException cancelled) {
            throw cancelled;
        } catch (AssetFormatException | DiscFormatException | WadFormatException | IOException failure) {
            lease.checkValid();
            LogUtils.getLogger().warn("Standing Rilgar taxi hull or rails could not be verified; seated service remains available",
                    failure);
            return null;
        }
    }

    private static @Nullable RilgarFloatMedia.Definition prepareFloat(OriginalCollisionProfile profile,
            Rac1StaticCollision.Result collision, Rac1MediaLease lease) throws IOException {
        if (profile != RilgarCollisionProfile.DISTRICT) return null;
        try {
            return RilgarFloatMedia.prepare(lease, collision);
        } catch (InterruptedIOException cancelled) {
            throw cancelled;
        } catch (AssetFormatException | DiscFormatException | WadFormatException | IOException failure) {
            lease.checkValid();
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

    static Rac1ExplosiveHits.Geometry prepareCaveWall(OriginalCollisionProfile profile,
            Callable<Rac1ExplosiveHits.Geometry> load) throws Exception {
        // Earlier saved identities never depended on this media section.
        if (!NovalisExteriorProfile.hasCaveWall(profile)) return null;
        var wall = load.call();
        if (wall == null) throw new IOException("Verified Novalis cave wall geometry is missing");
        return wall;
    }

    static Map<ResourceKey<Level>, Prepared> await(Source source, Collection<OriginalCollisionProfile> profiles,
            Map<ResourceKey<Level>, NovalisCollisionIdentity> saved, boolean integrated)
            throws Exception {
        var load = Util.backgroundExecutor().submit(() -> load(source, profiles, saved, Slice.SERVER_COLLISION, true,
                integrated && KerwanTowerMedia.ENABLED, integrated && RilgarTaxiMedia.standingEnabled()));
        try {
            return load.get(LOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } finally {
            load.cancel(true);
        }
    }
}
