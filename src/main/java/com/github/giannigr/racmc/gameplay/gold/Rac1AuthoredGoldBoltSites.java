package com.github.giannigr.racmc.gameplay.gold;

import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldBoltSites;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.gameplay.worldgen.Rac1AuthoredObjects;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Reviewed original placements shared by server collection, owner playback and observers. */
public final class Rac1AuthoredGoldBoltSites {
    private static final Map<ResourceLocation, List<Site>> SITES =
            Map.of(NovalisLevel.LEVEL.location(), NovalisGoldBoltSites.SITES);

    static {
        SITES.forEach((dimension, sites) -> {
            if (sites.size() > Byte.SIZE || sites.stream().anyMatch(site -> !site.dimension().equals(dimension))) {
                throw new IllegalStateException("Invalid authored Gold Bolt sites for " + dimension);
            }
        });
    }

    private Rac1AuthoredGoldBoltSites() {}

    public record Site(ResourceLocation dimension, int row, UUID receipt, Vec3 pickupPoint, float renderScale) {
        public static Site moby(ResourceLocation dimension, Rac1AuthoredObjects.Key key, Vec3 pickupPoint, float scale) {
            return new Site(dimension, key.row(), key.receiptId(dimension), pickupPoint, scale);
        }

        public AABB clearance() {
            return new AABB(pickupPoint, pickupPoint).inflate(.24);
        }

        public BlockPos sceneCell() {
            return BlockPos.containing(pickupPoint);
        }

        public Vec3 idlePoint(double seconds) {
            return pickupPoint.add(0, .08 * Math.sin(seconds * Math.PI / 2), 0);
        }

        public boolean matches(ResourceLocation dimension, BlockPos cell, UUID receipt) {
            return this.dimension.equals(dimension) && this.receipt.equals(receipt) && sceneCell().equals(cell);
        }
    }

    public static List<Site> forDimension(ResourceLocation dimension) {
        return SITES.getOrDefault(dimension, List.of());
    }

    /** The shared ceremony packets already carry the full authored identity. */
    public static @Nullable Site matchingSite(ResourceLocation dimension, BlockPos cell, UUID receipt) {
        for (var site : forDimension(dimension)) {
            if (site.matches(dimension, cell, receipt)) return site;
        }
        return null;
    }
}
