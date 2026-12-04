package com.github.giannigr.racmc.novalis;

import com.github.giannigr.racmc.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.worldgen.Rac1AuthoredObjects;
import java.util.List;
import java.util.UUID;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Level 01 class 1134 rows; both supported editions use these same source anchors. */
public final class NovalisGoldBoltSites {
    public static final List<Site> SITES = List.of(
            site(958, 94.514671, 103.085724, 56.795090),
            site(959, 241.518494, 103.589874, 87.5),
            site(960, 36.737316, 117.654739, 46.581749));

    private NovalisGoldBoltSites() {}

    public record Site(int row, UUID receipt, Vec3 origin) {
        /** The spin/bob and pickup are above the placement pivot (which may be below the floor). */
        public Vec3 pickupPoint() {
            return origin.add(0, .45, 0);
        }

        public AABB clearance() {
            return new AABB(pickupPoint(), pickupPoint()).inflate(.24);
        }
    }

    private static Site site(int row, double x, double y, double z) {
        var key = new Rac1AuthoredObjects.Key(Rac1ArtLevel.NOVALIS.number(), row);
        return new Site(row, key.receiptId(NovalisLevel.LEVEL.location()), NovalisLevel.sourceToWorld(x, y, z));
    }
}
