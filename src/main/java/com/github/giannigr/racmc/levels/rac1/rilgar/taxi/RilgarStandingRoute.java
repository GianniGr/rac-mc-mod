package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import com.github.giannigr.racmc.games.rac1.asset.level.RilgarTaxiRailSource;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Deck;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Motion;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Pose;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Rail;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Segment;
import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Stop;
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
        var pivot = RilgarCourseTransform.sourceToWorld(centre.x, centre.y, centre.z);
        return new Stop(dock.stop(), new Pose(pivot, RilgarCourseTransform.sourceToWorldYaw(dock.yaw())));
    }
}
