package com.github.giannigr.racmc.gameplay.movers.platform;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LiftSources.LiftScan;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.MemberSpec;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Coverage;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec.Extent;
import com.github.giannigr.racmc.levels.loading.LiftImportSpec.Point;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisMeshContacts;
import com.google.common.hash.HashCode;
import com.google.common.hash.Hasher;
import com.google.common.hash.Hashing;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Verified data for the fixed-heading, two-stop adapter; mutable world checks belong to NovalisPlatforms. */
public final class ControlledLiftInstall {
    private static final int REPORT_LIMIT = 32;
    private static final double FOOT_RADIUS = .3;
    private static final double RIDER_HEIGHT = 1.8;
    private static final double DOCK_CONTACT = 1.0 / 32;

    private ControlledLiftInstall() {}

    @FunctionalInterface
    public interface SourceToWorld {
        Vec3 map(double x, double y, double z);
    }

    /** Current admitted layouts are +X, -Z, +Y with a uniform blocks-per-source-unit scale. */
    public static final class Layout {
        private final LevelId archive;
        private final SourceToWorld transform;
        private final Vec3 worldAtSourceZero;
        private final double scale;

        public Layout(LevelId archive, SourceToWorld transform, double scale) {
            this.archive = Objects.requireNonNull(archive);
            this.transform = Objects.requireNonNull(transform);
            this.worldAtSourceZero = transform.map(0, 0, 0);
            this.scale = scale;
            if (!Double.isFinite(worldAtSourceZero.lengthSqr()) || !(scale >= 1.0 / 64 && scale <= 64)
                    || transform.map(1, 0, 0).distanceToSqr(worldAtSourceZero.add(scale, 0, 0)) > 1E-16
                    || transform.map(0, 1, 0).distanceToSqr(worldAtSourceZero.add(0, 0, -scale)) > 1E-16
                    || transform.map(0, 0, 1).distanceToSqr(worldAtSourceZero.add(0, scale, 0)) > 1E-16) {
                throw new IllegalArgumentException("Invalid lift collision layout");
            }
        }

        Vec3 world(Point source) {
            return transform.map(source.x(), source.y(), source.z());
        }

        private Point source(double x, double y, double z) {
            return new Point((x - worldAtSourceZero.x) / scale, (worldAtSourceZero.z - z) / scale,
                    (y - worldAtSourceZero.y) / scale);
        }

        Extent sourceBounds(AABB box) {
            return new Extent(source(box.minX, box.minY, box.maxZ), source(box.maxX, box.maxY, box.minZ));
        }

        public Extent area(OriginalCollisionProfile.Footprint footprint) {
            return sourceBounds(new AABB(footprint.minChunkX() * 16.0, footprint.minY(), footprint.minChunkZ() * 16.0,
                    (footprint.maxChunkX() + 1.) * 16, footprint.maxY(), (footprint.maxChunkZ() + 1.) * 16));
        }
    }

    /** Independently fitted cap, adjacent grounded docks and cadence. Both proofs bind the scan's authored evidence. */
    public record Approval(MemberSpec source, NovalisCollisionIdentity collision, Extent area, Extent sweep,
                           double capHalfWidth, double capDepth, double capAbovePivot,
                           Point lowerFooting, Point upperFooting, int travelTicks, int rampTicks,
                           String serverLayoutDigest, String clientLayoutDigest) {}

    record Fit(LiftImportSpec source, PlatformRoute route, AABB sweep, AABB lowerDock, AABB upperDock,
               double scale, double capAbovePivot, String layoutDigest) {
        boolean atOppositeDock(Vec3 feet, Vec3 opposite) {
            var departure = source.departure();
            return Math.hypot(feet.x - opposite.x, feet.z - opposite.z) < departure.horizontalRange() * scale
                    && Math.abs(feet.y - (opposite.y - capAbovePivot)) < departure.heightTolerance() * scale;
        }

        boolean conflicts(Fit other) {
            return intersects(other.sweep) || intersects(other.lowerDock) || intersects(other.upperDock);
        }

        private boolean intersects(AABB box) {
            return sweep.intersects(box) || lowerDock.intersects(box) || upperDock.intersects(box);
        }
    }

    public static final class Staged {
        public static final Staged EMPTY = new Staged(null, null, null, Map.of(), List.of());
        private final OriginalCollisionProfile profile;
        private final NovalisCollisionIdentity identity;
        private final TriangleMesh baked;
        private final Map<Integer, Fit> fits;
        private final List<Coverage> coverage;

        private Staged(OriginalCollisionProfile profile, NovalisCollisionIdentity identity, TriangleMesh baked,
                       Map<Integer, Fit> fits, List<Coverage> coverage) {
            this.profile = profile;
            this.identity = identity;
            this.baked = baked;
            this.fits = Map.copyOf(fits);
            this.coverage = List.copyOf(coverage);
        }

        public List<Coverage> coverage() { return coverage; }

        public boolean matches(OriginalCollisionProfile profile, NovalisCollisionIdentity identity,
                               Rac1StaticCollision.Result collision) {
            return fits.isEmpty() || this.profile == profile && this.identity.equals(identity) && baked == collision.mesh();
        }

        /** The actual Prepared attach uses the exact level-local baked binding on both logical sides. */
        public void attach(Level level) {
            if (!fits.isEmpty() && active(level)) NovalisPlatforms.install(level, this);
        }

        boolean active(Level level) {
            return level.dimension().equals(profile.level()) && LevelTriangleMeshes.baked(level) == baked;
        }

        Map<Integer, Fit> fits() { return fits; }
    }

    public static Staged stage(LiftScan scan, Layout layout, OriginalCollisionProfile profile,
                               NovalisCollisionIdentity identity, Rac1StaticCollision.Result collision,
                               List<Approval> approvals) {
        var area = layout.area(profile.footprint());
        var bySource = new HashMap<MemberSpec, List<Approval>>();
        for (var approval : approvals) {
            if (identity.equals(approval.collision())) {
                bySource.computeIfAbsent(approval.source(), unused -> new ArrayList<>()).add(approval);
            }
        }
        var fits = new HashMap<Integer, Fit>();
        var coverage = new ArrayList<>(scan.coverage());
        boolean matching = scan.area().equals(area) && scan.namespace().level().equals(layout.archive)
                && identity.profile() == profile.version() && profile.digests().contains(identity.digest())
                && identity.digest().equals(collision.geometrySha256()) && layout.scale == collision.blocksPerSourceUnit()
                && collision.solidBounds().filter(profile.footprint()::contains).isPresent();
        for (int i = 0; i < scan.rows().size(); i++) {
            var row = scan.rows().get(i);
            if (row.candidate().isEmpty()) continue;
            int placement = row.source().source().row();
            var choices = bySource.getOrDefault(row.source(), List.of());
            String detail = "EXACT_FIT_NOT_APPROVED";
            if (NovalisPlatforms.registeredRoute(profile.level(), placement) != null) {
                detail = "EXISTING_OWNER_RETAINED";
            } else if (matching && choices.size() == 1) {
                var approval = choices.getFirst();
                var fit = scan.admit(row.source(), approval.area(), approval.sweep(), (source, sweep) ->
                        verify(source, approval, layout, profile, collision));
                fit.ifPresent(value -> fits.put(placement, value));
                detail = fit.isPresent() ? "VERIFIED_FIT_PENDING_LIVE_OWNER" : "EXACT_FIT_REFUSED";
            } else if (!matching || choices.size() > 1) {
                detail = "EXACT_FIT_REFUSED";
            }
            coverage.set(i, new Coverage(coverage.get(i).scope(), Support.UNRESOLVED, detail));
        }
        var conflicting = fits.values().stream().filter(fit -> fits.values().stream()
                .anyMatch(other -> other != fit && fit.conflicts(other))).map(fit -> fit.route().placement()).toList();
        for (int i = 0; i < scan.rows().size(); i++) {
            if (conflicting.contains(scan.rows().get(i).source().source().row())) {
                coverage.set(i, new Coverage(coverage.get(i).scope(), Support.UNRESOLVED, "LIFT_FITS_CONFLICT"));
            }
        }
        conflicting.forEach(fits::remove);
        if (coverage.size() > REPORT_LIMIT) {
            int omitted = coverage.size() - REPORT_LIMIT;
            coverage.subList(REPORT_LIMIT, coverage.size()).clear();
            coverage.add(new Coverage("lifts/more", Support.UNRESOLVED, omitted + " additional lift rows omitted"));
        }
        return new Staged(profile, identity, collision.mesh(), fits, coverage);
    }

    private static Optional<Fit> verify(LiftImportSpec source, Approval approval, Layout layout,
                                        OriginalCollisionProfile profile, Rac1StaticCollision.Result collision) {
        if (!(approval.capHalfWidth() > 0) || !Double.isFinite(approval.capHalfWidth())
                || !(approval.capDepth() > 0) || !Double.isFinite(approval.capDepth())
                || !Double.isFinite(approval.capAbovePivot())
                || approval.travelTicks() < 1 || approval.rampTicks() < 0) return Optional.empty();
        var lower = layout.world(source.lower()).add(0, approval.capAbovePivot(), 0);
        var upper = layout.world(source.upper()).add(0, approval.capAbovePivot(), 0);
        var route = new PlatformRoute(source.source().source().row(), source.source().classId(),
                approval.capHalfWidth(), approval.capDepth(), approval.travelTicks(), 0, 0,
                PlatformRoute.Activation.BOARD_OR_CALL, source.initialDock() == LiftImportSpec.Dock.UPPER,
                approval.rampTicks(), List.of(lower, upper), PlatformRoute.ENDPOINT_TIMES);
        var deck = route.deck(lower);
        var riders = riderEnvelope(route, lower);
        var step = upper.subtract(lower);
        var sweep = deck.minmax(riders).expandTowards(step);
        // The serialized pivots remain part of the source envelope even when the fitted cap is above them.
        var sourceSweep = layout.sourceBounds(sweep).union(new Extent(source.lower(), source.upper()));
        var lowerFeet = layout.world(approval.lowerFooting());
        var upperFeet = layout.world(approval.upperFooting());
        var lowerDock = standing(lowerFeet);
        var upperDock = standing(upperFeet);
        var bounds = sweep.minmax(lowerDock).minmax(upperDock);
        var baked = collision.mesh();
        String digest = layoutDigest(source, approval, layout, profile);
        var fit = new Fit(source, route, sweep, lowerDock, upperDock, layout.scale, approval.capAbovePivot(), digest);
        if (!(step.y > 0) || !profile.footprint().contains(bounds)
                || !approval.area().contains(layout.sourceBounds(bounds))
                || !approval.sweep().equals(sourceSweep)
                || !digest.equals(approval.serverLayoutDigest()) || !digest.equals(approval.clientLayoutDigest())
                || NovalisPlatforms.overlapsRegisteredRoute(profile.level(), bounds)
                || !clearBothWays(baked, deck, step) || !clearBothWays(baked, riders, step)
                || !fit.atOppositeDock(lowerFeet, lower) || !fit.atOppositeDock(upperFeet, upper)
                || !dock(baked, route, lower, lowerFeet, lowerDock) || !dock(baked, route, upper, upperFeet, upperDock)) {
            return Optional.empty();
        }
        return Optional.of(fit);
    }

    static AABB riderEnvelope(PlatformRoute route, Vec3 top) {
        double width = route.halfWidth() + FOOT_RADIUS;
        return new AABB(top.x - width, top.y, top.z - width, top.x + width, top.y + RIDER_HEIGHT, top.z + width);
    }

    private static AABB standing(Vec3 feet) {
        return new AABB(feet.x - FOOT_RADIUS, feet.y, feet.z - FOOT_RADIUS,
                feet.x + FOOT_RADIUS, feet.y + RIDER_HEIGHT, feet.z + FOOT_RADIUS);
    }

    private static boolean clearBothWays(TriangleMesh baked, AABB box, Vec3 step) {
        return NovalisMeshContacts.clearSweep(baked, box, step)
                && NovalisMeshContacts.clearSweep(baked, box.move(step), step.reverse());
    }

    private static boolean dock(TriangleMesh baked, PlatformRoute route, Vec3 top, Vec3 feet, AABB stand) {
        return Math.abs(feet.y - top.y) <= DOCK_CONTACT
                && !stand.intersects(route.deck(top).inflate(0, DOCK_CONTACT, 0))
                && !baked.overlaps(stand) && TriangleMovement.supported(baked, stand, DOCK_CONTACT)
                && clearBothWays(baked, stand, new Vec3(top.x - feet.x, 0, top.z - feet.z));
    }

    /** Stable proof identity; no lease, Level instance, entity UUID, or other transient view state. */
    static String layoutDigest(LiftImportSpec source, Approval approval, Layout layout, OriginalCollisionProfile profile) {
        var key = source.source().source();
        var namespace = key.namespace();
        var hash = Hashing.sha256().newHasher().putUnencodedChars("racmc-controlled-lift-v2");
        hashText(hash, profile.level().location().toString());
        hash.putInt(approval.collision().profile())
                .putBytes(HashCode.fromString(approval.collision().digest()).asBytes());
        hashArchive(hash, layout.archive);
        hashArchive(hash, namespace.level());
        hashText(hash, namespace.verifiedEdition());
        hash.putInt(key.version()).putInt(key.row()).putInt(source.source().classId())
                .putInt(source.source().spawnIdentityWord())
                .putBytes(HashCode.fromString(source.authoredFitDigest()).asBytes())
                .putDouble(layout.worldAtSourceZero.x).putDouble(layout.worldAtSourceZero.y)
                .putDouble(layout.worldAtSourceZero.z).putDouble(layout.scale);
        hashPoint(hash, source.lower());
        hashPoint(hash, source.upper());
        hashText(hash, source.initialDock().name());
        hashText(hash, source.departure().name());
        hash.putDouble(source.departure().horizontalRange()).putDouble(source.departure().heightTolerance());
        for (var extent : List.of(source.witnessExtent(), approval.area(), approval.sweep())) {
            hashPoint(hash, extent.min());
            hashPoint(hash, extent.max());
        }
        hashPoint(hash, approval.lowerFooting());
        hashPoint(hash, approval.upperFooting());
        return hash.putDouble(approval.capHalfWidth()).putDouble(approval.capDepth()).putDouble(approval.capAbovePivot())
                .putInt(approval.travelTicks()).putInt(approval.rampTicks()).hash().toString();
    }

    private static void hashText(Hasher hash, String value) {
        hash.putInt(value.length()).putUnencodedChars(value);
    }

    private static void hashArchive(Hasher hash, LevelId archive) {
        hashText(hash, archive.game().name());
        hash.putInt(archive.number());
    }

    private static void hashPoint(Hasher hash, Point point) {
        hash.putDouble(point.x()).putDouble(point.y()).putDouble(point.z());
    }
}
