package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Deck;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Motion;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Pose;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Rail;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Segment;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Stop;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarTaxiDiscovery;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarTaxiRailSource;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import java.util.ArrayList;
import net.minecraft.util.Mth;

/** Adapts the working Minecraft taxi path and cadence, with the verified standing dock endpoints. */
final class RilgarStandingRoute {
    private RilgarStandingRoute() {}

    static com.github.giannigr.racmc.gameplay.taxi.TaxiRoute fitted(RilgarTaxiRailSource source, Deck deck) {
        var waterfront = stop(source.waterfront());
        var plaza = stop(source.plaza());
        return new com.github.giannigr.racmc.gameplay.taxi.TaxiRoute(rail(TaxiRoute.OUTBOUND, waterfront, plaza),
                rail(TaxiRoute.RETURN, plaza, waterfront), deck);
    }

    /** Called only after both source directions match the pinned override. */
    static Rail fitted(RilgarTaxiDiscovery.Departure departure) {
        return rail(departure.from().stop() == 2 ? TaxiRoute.OUTBOUND : TaxiRoute.RETURN,
                stop(departure.from()), stop(departure.to()));
    }

    static Rail rail(TaxiRoute seated, Stop from, Stop to) {
        var ticks = new ArrayList<Motion>();
        Pose previous = from.pose();
        for (double distance = 0; distance < seated.length;) {
            double next = seated.advance(distance);
            var segments = new ArrayList<Segment>(TaxiRoute.SWEEP_STEPS);
            for (int step = 1; step <= TaxiRoute.SWEEP_STEPS; step++) {
                var sample = seated.pose(TaxiRoute.sweepDistance(distance, next, step));
                var pose = next == seated.length && step == TaxiRoute.SWEEP_STEPS
                        ? to.pose() : new Pose(sample.pivot(), sample.yaw());
                segments.add(new Segment(previous, pose, Mth.wrapDegrees(pose.yaw() - previous.yaw())));
                previous = pose;
            }
            ticks.add(new Motion(segments));
            distance = next;
        }
        return new Rail(from, to, ticks);
    }

    private static Stop stop(RilgarTaxiRailSource.Dock dock) {
        var centre = dock.centre();
        return stop(dock.stop(), centre.x, centre.y, centre.z, dock.yaw());
    }

    private static Stop stop(RilgarTaxiDiscovery.Dock dock) {
        var centre = dock.cuboid().centre();
        return stop(dock.stop(), centre.x(), centre.y(), centre.z(), dock.cuboid().rotation().z());
    }

    private static Stop stop(int id, double x, double y, double z, float yaw) {
        var pivot = RilgarCourseTransform.sourceToWorld(x, y, z);
        return new Stop(id, new Pose(pivot, RilgarCourseTransform.sourceToWorldYaw(yaw)));
    }
}
