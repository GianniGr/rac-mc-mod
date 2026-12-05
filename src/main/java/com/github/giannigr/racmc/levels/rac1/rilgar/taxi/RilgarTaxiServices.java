package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Deck;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Rail;
import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelReader;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarTaxiDiscovery;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarTaxiDiscovery.Departure;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarTaxiDiscovery.Service;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarTaxiDiscovery.ServiceId;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarTaxiRailSource;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Coverage;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Data;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;

/** Worker-side staging for an already admitted Rilgar collision profile. Owns no lease or live taxi state. */
public final class RilgarTaxiServices {
    public record ServiceKey(ResourceLocation profileLevel, int profileVersion, ServiceId source) {}

    /** A profile-specific fitter provides admitted world poses and tick motion for one direction. */
    @FunctionalInterface
    public interface RailFit {
        Optional<Rail> fit(Departure departure);
    }

    public record Staged(Map<ServiceKey, Service> services) {
        public Staged { services = Map.copyOf(services); }

        /** The current standing controller takes one reciprocal pair with matching arrival docks. */
        public Optional<TaxiRoute> fit(ServiceKey key, int from, Deck deck, RailFit fit) {
            return pair(key, from).flatMap(pair -> makeRoute(pair, deck, fit));
        }

        /** Explicit opt-in by service key, with the original two-edition fitted geometry pins. */
        public Optional<TaxiRoute> fitPinned(ServiceKey key, Deck deck) {
            return pair(key, 2).filter(pair -> RilgarTaxiRailSource.matchesFittedPair(pair.outbound(), pair.inbound()))
                    .flatMap(pair -> makeRoute(pair, deck, departure -> Optional.of(RilgarStandingRoute.fitted(departure))));
        }

        private Optional<Pair> pair(ServiceKey key, int from) {
            var service = services.get(key);
            if (service == null || !service.id().equals(key.source()) || service.scenario().isEmpty()) {
                return Optional.empty();
            }
            var scenario = service.scenario().get();
            var outbound = scenario.departures().stream().filter(leg -> leg.from().stop() == from).findFirst();
            if (outbound.isEmpty()) return Optional.empty();
            int to = outbound.get().to().stop();
            var inbound = scenario.departures().stream()
                    .filter(leg -> leg.from().stop() == to && leg.to().stop() == from).findFirst();
            if (inbound.isEmpty() || scenario.departures().stream().anyMatch(leg ->
                    leg.from().stop() != from && leg.from().stop() != to
                            && (leg.to().stop() == from || leg.to().stop() == to))) {
                return Optional.empty();
            }
            if (!joinsDock(outbound.get()) || !joinsDock(inbound.get())) return Optional.empty();
            return Optional.of(new Pair(outbound.get(), inbound.get()));
        }
    }

    private record Pair(Departure outbound, Departure inbound) {}

    private RilgarTaxiServices() {}

    /**
     * Call inside the loader's preparation, after checking the exact collision profile and footprint.
     * The owner retains loader identity/generation and rechecks them before any future installation.
     */
    public static Data<Staged> stage(Rac1LevelReader.Source source, OriginalCollisionProfile profile,
                                     RilgarTaxiDiscovery.Inputs inputs)
            throws AssetFormatException, DiscFormatException, IOException, WadFormatException {
        if (source.level() != Rac1ArtLevel.RILGAR_RACE_COURSE || !profile.level().equals(RilgarRaceCourse.LEVEL)) {
            throw new IllegalArgumentException("Rilgar taxi discovery requires the Rilgar source and profile");
        }
        var revision = source.lease().revision();
        if (revision != Rac1DiscRevision.NTSC_U_V1_00) {
            return new Data<>(new Staged(Map.of()), List.of(new Coverage("class-998",
                    Support.UNRESOLVED, "PAL class-998 callback and owner-list equivalence are unproven")));
        }
        return stageNtsc(source.gameplay(), profile.level().location(), profile.version(), inputs);
    }

    private static Data<Staged> stageNtsc(Rac1Gameplay gameplay, ResourceLocation profileLevel, int profileVersion,
                                          RilgarTaxiDiscovery.Inputs inputs) {
        var resolved = RilgarTaxiDiscovery.resolveNtsc(gameplay, inputs);
        var services = new LinkedHashMap<ServiceKey, Service>();
        var coverage = new ArrayList<Coverage>();
        coverage.add(new Coverage("class-998", Support.UNRESOLVED,
                "Retail owner-list census, visit/mission mapping and runtime admission are unproven"));
        for (var service : resolved.services()) {
            String scope = "class-998/group/" + service.id().ownerGroup();
            services.put(new ServiceKey(profileLevel, profileVersion, service.id()), service);
            if (service.scenario().isEmpty()) {
                coverage.add(new Coverage(scope, Support.UNRESOLVED, service.detail()));
            } else {
                coverage.add(new Coverage(scope, Support.SCENERY_ONLY,
                        service.detail() + "; staged only, no runtime admission"));
            }
        }
        for (var row : resolved.unlinked()) {
            coverage.add(new Coverage("class-998/row/" + row.row(), Support.UNRESOLVED, row.detail()));
        }
        return new Data<>(new Staged(services), coverage);
    }

    private static boolean joinsDock(Departure leg) {
        return leg.arrival().index() == leg.to().cuboid().index();
    }

    private static Optional<TaxiRoute> makeRoute(Pair pair, Deck deck, RailFit fit) {
        var outbound = fit.fit(pair.outbound());
        var inbound = fit.fit(pair.inbound());
        if (outbound.isEmpty() || inbound.isEmpty() || !matches(outbound.get(), pair.outbound())
                || !matches(inbound.get(), pair.inbound())
                || !outbound.get().source().equals(inbound.get().destination())
                || !outbound.get().destination().equals(inbound.get().source())) {
            return Optional.empty();
        }
        return Optional.of(new TaxiRoute(outbound.get(), inbound.get(), deck));
    }

    private static boolean matches(Rail rail, Departure departure) {
        return rail.source().id() == departure.from().stop() && rail.destination().id() == departure.to().stop();
    }
}
