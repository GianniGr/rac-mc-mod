package com.github.giannigr.racmc.ship;

import com.github.giannigr.racmc.asset.ship.GreenShipCockpitOpening;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Measured exterior ratio and shared access geometry for the proportional retest. */
public final class ShipCockpitRefit {
    /** Isolated regression/test escape hatch. Both peers must use the same profile. */
    static final boolean ENABLED = !Boolean.getBoolean("racmc.shipLegacyProfile");
    public static final ShipCockpitProfile CANDIDATE =
            new ShipCockpitProfile(1.331490788, 10.40F, 4.05F,
                    new Vec3(.45, 1.21, 2), new Vec3(0, 4.15, 2.12));
    /** Left chair contact origin and full measured companion drawing envelope, in hull space. */
    public static final Vec3 CLANK_SEAT = new Vec3(-.43, 1.67, 2);
    public static final AABB CLANK_BAY = new AABB(-.65, 1.67, 1.69, -.21, 2.33, 2.31);
    public static final GreenShipCockpitOpening.Bounds OPENING =
            new GreenShipCockpitOpening.Bounds(-.68F, 1.15F, 1.25F, 1.60F, 4.10F, 3.41F);

    private ShipCockpitRefit() {}

    public static ShipCockpitProfile activeProfile() {
        return ENABLED ? CANDIDATE : ShipCockpitProfile.CURRENT;
    }
    /**
     * Three-leg path: up outside, across above the roof, then from the inboard
     * sill to the right seat. Only the last leg is diagonal; exit reverses it.
     */
    public static List<Vec3> waypoints(Vec3 outside) {
        if (!Double.isFinite(outside.x) || !Double.isFinite(outside.y) || !Double.isFinite(outside.z)
                || outside.y > CANDIDATE.sillLocal().y) {
            throw new IllegalArgumentException("Invalid cockpit approach");
        }
        return List.of(outside, new Vec3(outside.x, CANDIDATE.sillLocal().y, outside.z),
                CANDIDATE.sillLocal(), CANDIDATE.seatLocal());
    }

    /** Padded bounding volume of the inboard leg; terrain checks still sweep the actual path. */
    public static AABB portalColumn() {
        var seat = CANDIDATE.seatLocal();
        var sill = CANDIDATE.sillLocal();
        return new AABB(sill.x - .325, seat.y - .025, seat.z - .325,
                seat.x + .325, sill.y + 1.825, sill.z + .325);
    }
}
