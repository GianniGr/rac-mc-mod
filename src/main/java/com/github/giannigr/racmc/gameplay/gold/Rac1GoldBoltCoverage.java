package com.github.giannigr.racmc.gameplay.gold;

import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toSet;

import com.github.giannigr.racmc.gameplay.gold.Rac1AuthoredGoldBoltSites.Site;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1GoldBoltSource.Census;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1GoldBoltSource.Location;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1GoldBoltSource.Placement;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Coverage;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Data;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.world.phys.Vec3;

/** Combines independent fit and visit evidence into a coverage-only pickup proof. */
public final class Rac1GoldBoltCoverage {
    private Rac1GoldBoltCoverage() {}

    /** Supplied by the geometry owner after checking the explicit pickup pose and clearance against this area. */
    public record Fit(Placement placement, Vec3 point, float renderScale) {}

    /** Supplied by the visit owner after resolving activation and progression for this placement. Omit if unknown. */
    public record Visit(Placement placement, boolean eligible) {}

    public enum State {
        OUTSIDE_AREA, INVALID_PROJECTION, FIT_UNVERIFIED, INVALID_FIT,
        VISIT_UNVERIFIED, VISIT_BLOCKED, CONFLICTING_EVIDENCE, STAGED
    }

    /** A staged site is a parity witness for a future integration, with no collection or observer authority. */
    public record Assessment(Placement placement, State state, Optional<Site> witness) {
        private Coverage coverage() {
            var key = placement.key();
            var support = switch (state) {
                case OUTSIDE_AREA, VISIT_BLOCKED -> Support.SCENERY_ONLY;
                default -> Support.UNRESOLVED;
            };
            String detail = switch (state) {
                case OUTSIDE_AREA -> "Source pivot is outside the admitted footprint";
                case INVALID_PROJECTION -> "Source pivot has no bounded projection";
                case FIT_UNVERIFIED -> "Pickup fit has not been independently verified";
                case INVALID_FIT -> "Fitted pickup pose or clearance is invalid for this footprint";
                case VISIT_UNVERIFIED -> "Visit eligibility has not been independently verified";
                case VISIT_BLOCKED -> "Pickup is blocked for the verified visit";
                case CONFLICTING_EVIDENCE -> "Fit or visit evidence disagrees for this placement";
                case STAGED -> "Fit and visit staged; both-edition parity and observer agreement pending";
            };
            return new Coverage("gold-bolt/" + key.level() + "/moby/" + key.row(), support, detail);
        }
    }

    /** Evidence must match the census row, projection, edition and profile; identical repeats are idempotent. */
    public static Data<List<Assessment>> stage(Census census, List<Fit> fits, List<Visit> visits) {
        var fitsByRow = fits.stream().collect(groupingBy(Fit::placement, toSet()));
        var visitsByRow = visits.stream().collect(groupingBy(Visit::placement, toSet()));
        var assessed = census.placements().stream().map(placement -> assess(placement,
                fitsByRow.getOrDefault(placement, Set.of()), visitsByRow.getOrDefault(placement, Set.of()))).toList();
        return new Data<>(assessed, assessed.stream().map(Assessment::coverage).toList());
    }

    private static Assessment assess(Placement placement, Set<Fit> fits, Set<Visit> visits) {
        if (placement.location() == Location.OUTSIDE_AREA) return withoutWitness(placement, State.OUTSIDE_AREA);
        if (placement.location() == Location.INVALID_PROJECTION) return withoutWitness(placement, State.INVALID_PROJECTION);
        if (fits.size() > 1 || visits.size() > 1) return withoutWitness(placement, State.CONFLICTING_EVIDENCE);
        if (fits.isEmpty()) return withoutWitness(placement, State.FIT_UNVERIFIED);

        var fit = fits.iterator().next();
        if (fit.point() == null || !Double.isFinite(fit.point().x) || !Double.isFinite(fit.point().y)
                || !Double.isFinite(fit.point().z) || !Float.isFinite(fit.renderScale()) || fit.renderScale() <= 0) {
            return withoutWitness(placement, State.INVALID_FIT);
        }
        var site = Site.moby(placement.area().dimension(), placement.key(), fit.point(), fit.renderScale());
        if (!placement.area().footprint().contains(site.clearance())) return withoutWitness(placement, State.INVALID_FIT);
        if (visits.isEmpty()) return withoutWitness(placement, State.VISIT_UNVERIFIED);
        if (!visits.iterator().next().eligible()) return withoutWitness(placement, State.VISIT_BLOCKED);
        return new Assessment(placement, State.STAGED, Optional.of(site));
    }

    private static Assessment withoutWitness(Placement placement, State state) {
        return new Assessment(placement, state, Optional.empty());
    }
}
