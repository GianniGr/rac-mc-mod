package com.github.giannigr.racmc.levels.rac1.novalis.waterworks;

import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Directed, open class-679 splines in block coordinates. */
public final class WaterworksRoute {
    static final double REACH = 12 * NovalisLevel.BLOCKS_PER_SOURCE_UNIT;
    private static final double LOOK_AHEAD = .3 * NovalisLevel.BLOCKS_PER_SOURCE_UNIT;
    private final List<List<Vec3>> paths;
    private final List<double[]> lengths;

    public WaterworksRoute(List<List<Vec3>> paths) {
        this.paths = paths.stream().map(List::copyOf).toList();
        this.lengths = this.paths.stream().map(WaterworksRoute::lengths).toList();
    }

    private static double[] lengths(List<Vec3> path) {
        var result = new double[path.size()];
        for (int i = 1; i < result.length; i++) result[i] = result[i - 1] + path.get(i).distanceTo(path.get(i - 1));
        return result;
    }

    public List<List<Vec3>> paths() { return paths; }

    record Sample(int path, double distance, double remaining, Vec3 point, Vec3 direction) {
        double stepSpeed() {
            double left = remaining / NovalisLevel.BLOCKS_PER_SOURCE_UNIT;
            double sourceSpeed = left < 8 ? 3 : left < 15 ? 4 : left < 30 ? 5 : 9;
            return sourceSpeed * NovalisLevel.BLOCKS_PER_SOURCE_UNIT / 20;
        }
    }

    @Nullable Sample nearest(Vec3 feet, @Nullable Sample previous) {
        Sample best = null;
        double bestHorizontal = REACH * REACH;
        for (int index = 0; index < paths.size(); index++) {
            if (previous != null && previous.path != index) continue;
            var path = paths.get(index);
            var length = lengths.get(index);
            int segment = 0;
            double nearest = Double.POSITIVE_INFINITY;
            double distance = 0;
            Vec3 point = null;
            for (int i = 0; i + 1 < path.size(); i++) {
                if (previous != null && (length[i + 1] < previous.distance - 2 || length[i] > previous.distance + 4)) {
                    continue;
                }
                Vec3 from = path.get(i);
                Vec3 delta = path.get(i + 1).subtract(from);
                double part = Math.clamp(feet.subtract(from).dot(delta) / delta.lengthSqr(), 0, 1);
                Vec3 candidate = from.add(delta.scale(part));
                double error = candidate.distanceToSqr(feet);
                if (error < nearest) {
                    nearest = error;
                    segment = i;
                    point = candidate;
                    distance = length[i] + part * (length[i + 1] - length[i]);
                }
            }
            if (point == null || Math.abs(point.y - feet.y) > 2) continue;
            double horizontal = point.subtract(feet).horizontalDistanceSqr();
            if (horizontal >= bestHorizontal) continue;
            double ahead = Math.min(length[length.length - 1], distance + LOOK_AHEAD);
            int next = segment;
            while (next < length.length - 2 && length[next + 1] < ahead) next++;
            Vec3 target = path.get(next).lerp(path.get(next + 1), (ahead - length[next]) / (length[next + 1] - length[next]));
            Vec3 direction = target.subtract(point);
            bestHorizontal = horizontal;
            best = new Sample(index, distance, length[length.length - 1] - distance, point,
                    new Vec3(direction.x, 0, direction.z).normalize());
        }
        return best;
    }
}
