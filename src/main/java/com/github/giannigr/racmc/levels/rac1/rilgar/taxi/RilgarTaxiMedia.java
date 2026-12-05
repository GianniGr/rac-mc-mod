package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarTaxiRailSource;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import net.minecraft.world.level.Level;

/** Level 05 standing-cab assets from the same verified admission as the baked terrain. */
public final class RilgarTaxiMedia {
    private final Rac1StaticCollision.Result baked;
    private final RilgarTaxiHull hull;
    private final RilgarTaxiRailSource rails;
    private final long generation;

    private RilgarTaxiMedia(Rac1StaticCollision.Result baked, RilgarTaxiHull hull,
                            RilgarTaxiRailSource rails, long generation) {
        this.baked = baked;
        this.hull = hull;
        this.rails = rails;
        this.generation = generation;
    }

    public static RilgarTaxiMedia prepare(Rac1MediaLease lease, Rac1StaticCollision.Result baked)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        var hull = RilgarTaxiHull.load(lease);
        var rails = RilgarTaxiRailSource.load(lease);
        lease.checkValid();
        return new RilgarTaxiMedia(baked, hull, rails, lease.generation());
    }

    RilgarTaxiRailSource rails() { return rails; }

    RilgarTaxiCollision collision(Level level) {
        return new RilgarTaxiCollision(level, hull, baked, generation);
    }

    public static boolean standingEnabled() { return RilgarStandingRide.ENABLED; }

    public void attach(Level level, boolean standing) {
        if (standing) {
            if (level.isClientSide) RilgarStandingRide.attachClient(level, this);
        } else {
            RilgarParkedTaxiPreview.attach(level, hull, baked.mesh(), generation);
        }
    }

    com.github.giannigr.racmc.gameplay.taxi.TaxiRoute fittedRoute(RilgarTaxiCollision collision) {
        return RilgarStandingRoute.fitted(rails, collision);
    }
}
