package com.github.giannigr.racmc.games.rac1.asset.level;

import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile.Footprint;
import com.github.giannigr.racmc.gameplay.worldgen.Rac1AuthoredObjects.Key;
import com.github.giannigr.racmc.games.rac1.asset.Rac1GoldBoltArt;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CollisionProfile.Transform;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.SourceIdentity;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Source census for the single supported Gold Bolt placement class. */
public final class Rac1GoldBoltSource {
    private Rac1GoldBoltSource() {}

    public enum Location { IN_AREA, OUTSIDE_AREA, INVALID_PROJECTION }

    /** Proofs are local to the exact source selection and admitted collision profile. */
    public record Area(SourceIdentity source, ResourceLocation dimension, NovalisCollisionIdentity collision,
                       Footprint footprint) {}

    /** The raw operands are evidence for the visit owner; this census assigns them no pickup semantics. */
    public record Placement(Area area, Rac1Gameplay.Moby moby, Rac1Gameplay.SpawnOperands spawn,
                            Vec3 worldPivot, Location location) {
        public Key key() { return new Key(area.source().level().number(), moby.row()); }
        public UUID receipt() { return key().receiptId(area.dimension()); }
    }

    public static final class Census {
        private final List<Placement> placements;

        private Census(List<Placement> placements) {
            this.placements = List.copyOf(placements);
        }

        public List<Placement> placements() { return placements; }
    }

    /**
     * Enumerate every class-1134 row in archive order, retaining the filtered rows for coverage.
     * The caller supplies the bounded gameplay snapshot from the same verified source selection,
     * and the exact profile and projection admitted for its target dimension.
     */
    public static Census census(Rac1Gameplay gameplay, SourceIdentity source, OriginalCollisionProfile profile,
            NovalisCollisionIdentity collision, Transform projection) {
        if (source.level().game() != Game.RAC1 || collision.profile() != profile.version()
                || !profile.digests().contains(collision.digest())) {
            throw new IllegalArgumentException("Expected an admitted RaC1 collision profile");
        }
        var area = new Area(source, profile.level().location(), collision, profile.footprint());
        var placements = new ArrayList<Placement>();
        for (var moby : gameplay.mobys()) {
            if (moby.classId() != Rac1GoldBoltArt.CLASS) continue;
            var pivot = moby.pivot();
            var world = projection.sourceToWorld(pivot.x(), pivot.y(), pivot.z());
            var location = Location.INVALID_PROJECTION;
            if (Transform.bounded(world)) {
                location = area.footprint().contains(new AABB(world, world)) ? Location.IN_AREA : Location.OUTSIDE_AREA;
            }
            placements.add(new Placement(area, moby, gameplay.spawnOperands(moby.row()), world, location));
        }
        return new Census(placements);
    }
}
