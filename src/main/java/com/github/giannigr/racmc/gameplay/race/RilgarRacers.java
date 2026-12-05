package com.github.giannigr.racmc.gameplay.race;

import static com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform.BLOCKS_PER_SOURCE_UNIT;

import com.github.giannigr.racmc.games.rac1.asset.level.RilgarRacerMedia.Routes;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Class 717 fits from the shared native course, using the four verified retail lane roles. */
final class RilgarRacers {
    // R43: pair of whole-disc L05 scans, class 717 racer number order. Lengths describe open
    // lane spans, not exact transit times or exact positions of the dynamic merge.
    private record Launch(double sourceLength, double railOffset) {}
    private static final List<Launch> LANES = List.of(
            new Launch(14.968591, -.43), new Launch(32.983222, .43), // lanes 98, 100
            new Launch(27.775054, -.2), new Launch(29.992119, .2)); // lanes 102, 99

    private RilgarRacers() {}

    static @Nullable List<RaceRival> original(Routes routes, TriangleMesh mesh, RaceRoute route, ServerLevel level) {
        var random = RandomSource.create();
        var rivals = new ArrayList<RaceRival>();
        var clear = nativeClearance(bounds -> {
            if (!level.getServer().isSameThread() || LevelTriangleMeshes.get(level).orElse(null) != mesh
                    || !MovingTriangleViews.candidates(level, bounds).isEmpty()) return null;
            return NovalisTerrainSupport.loadedBlocks(level, bounds);
        });
        for (int i = 0; i < routes.lanes().size(); i++) {
            var feet = OriginalRivalMotion.launchFeet(routes.lanes().get(i), mesh);
            if (feet == null) return null;
            var motion = new OriginalRivalMotion(routes, i, mesh, feet, () -> random.nextInt(100), clear);
            rivals.add(new RaceRival(i, pace(i), motion, route));
        }
        return List.copyOf(rivals);
    }

    static Predicate<AABB> nativeClearance(Function<AABB, @Nullable CollisionGetter> loadedBlocks) {
        return bounds -> {
            var blocks = loadedBlocks.apply(bounds);
            // Conservatively test the entire swept box, including board and rider clearance.
            return blocks != null && blocks.noBlockCollision(null, bounds);
        };
    }

    static List<RaceRival.Lane> fit(List<RaceCourse.Pose> grid, List<List<Vec3>> legs, RaceGate line) {
        if (grid.size() != LANES.size() + 1) throw new IllegalArgumentException("Expected one player and four Rilgar rivals");
        var center = new ArrayList<Vec3>();
        for (var leg : legs) {
            for (Vec3 point : leg) {
                if (center.isEmpty() || !point.equals(center.getLast())) center.add(point);
            }
        }
        if (center.getLast().equals(center.getFirst())) center.removeLast();
        if (center.size() < 3 || center.getFirst().distanceToSqr(line.center()) > 1e-8) {
            throw new IllegalArgumentException("Rilgar rail must begin at the finish line");
        }
        var rivals = new ArrayList<RaceRival.Lane>();
        for (int i = 0; i < LANES.size(); i++) rivals.add(fitLane(i, LANES.get(i), grid.get(i + 1), center, line));
        return List.copyOf(rivals);
    }

    private static RaceRival.Lane fitLane(int number, Launch profile, RaceCourse.Pose start, List<Vec3> center,
                                          RaceGate line) {
        var rail = new ArrayList<RaceRival.Point>();
        for (int i = 0; i < center.size(); i++) {
            Vec3 from = center.get(Math.floorMod(i - 1, center.size()));
            Vec3 to = center.get((i + 1) % center.size());
            Vec3 forward = i == 0 ? line.forward() : to.subtract(from).multiply(1, 0, 1).normalize();
            Vec3 side = new Vec3(forward.z, 0, -forward.x);
            rail.add(new RaceRival.Point(center.get(i).add(side.scale(profile.railOffset)), false));
        }

        var launch = new ArrayList<RaceRival.Point>();
        launch.add(new RaceRival.Point(start.feet(), false));
        Vec3 first = rail.getFirst().feet();
        if (line.signedDistance(start.feet()) < -1) {
            // Retain the verified initial lane heading before converging toward the fitted rail.
            launch.add(new RaceRival.Point(start.feet().add(Vec3.directionFromRotation(0, start.yaw()).scale(.75)), false));
        }
        launch.add(rail.getFirst());
        double remaining = profile.sourceLength * BLOCKS_PER_SOURCE_UNIT
                - first.subtract(start.feet()).horizontalDistance();
        int joined = 0;
        while (joined < rail.size() - 2 && remaining > 0) {
            var from = rail.get(joined);
            var next = rail.get(joined + 1);
            double length = next.feet().subtract(from.feet()).horizontalDistance();
            if (length > remaining) {
                var merge = new RaceRival.Point(from.feet().lerp(next.feet(), remaining / length), false);
                rail.add(joined + 1, merge);
                launch.add(merge);
                joined++;
                break;
            }
            launch.add(next);
            remaining -= length;
            joined++;
        }
        var circuit = new ArrayList<>(rail.subList(joined, rail.size()));
        circuit.addAll(rail.subList(0, joined));
        return new RaceRival.Lane(number, start.yaw(), launch, circuit, pace(number));
    }

    private static RaceRival.Pace pace(int number) {
        double speed = BLOCKS_PER_SOURCE_UNIT / 20;
        double acceleration = speed / 20;
        double laneBonus = 1.55 * number;
        return new RaceRival.Pace((17 + laneBonus) * speed, (24 + laneBonus) * speed, 19 * speed,
                60, 234, 3 * speed, -1.5 * speed, speed,
                15 * acceleration, 7 * acceleration, 20 * acceleration);
    }
}
