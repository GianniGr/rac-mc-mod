package com.github.giannigr.racmc.levels.rac1.rilgar;

import static com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform.sourceToWorld;
import static com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform.sourceToWorldYaw;

import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse.Gate;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse.Pose;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarTrackGeometry.Patch;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Authored deck, bank, and ramp cross-sections fitted to the visible L05 race district. */
final class RilgarTrackLayout {
    private static final double CHECKPOINT_EDGE_MARGIN = 4.5;
    private static final double CHECKPOINT_EXTRA_HEADROOM = 4;
    // A held flat-ground hop peaks at about 2.9 blocks. Allow extra rise from the
    // approach grade and ramp launches where they meet this road-level window.
    private static final double ROAD_HEADROOM = 6;

    static final Pose ENTRY = pose(248.5, 288.8, 76, -2.1);
    static final Pose EXIT = pose(244.8, 288, 76, -2.1);
    static final List<Pose> START_GRID = List.of(
            pose(247, 287, 76, -2.1),
            pose(241.95, 275.10, 76, -1.762),
            pose(245.50, 279.70, 76, -1.822),
            pose(243.20, 281.20, 76, -1.919),
            pose(239.90, 276.85, 76, -2.375));

    // The retail board's water recovery plane (source Z 61.4) is below the race deck.
    static final AABB RACING_BOUNDS = new AABB(-152, 54.05, -149, 93, 105, 61);

    private static final Slice FINISH = level(240.04, 274.41, 76, -31, 7.8, 7.5);
    private static final Slice FIRST_BEND = level(201.75, 223.4, 76, -76, 8, 7.3);
    private static final Slice NARROW_WEST = level(110, 275.25, 68, -120, 4, 3.4);
    private static final Slice WEST_TURN = level(65.9, 337.75, 68, 160, 4.8, 2.7);
    private static final Slice LOWER_TUNNEL = level(99, 418, 68, 162, 7.1, 8.2);
    private static final Slice NORTH_TURN = level(155, 459.7, 68, 75, 7.5, 7.8);
    private static final Slice INTERIOR = bank(227.5, 431.25, 67.8, 104, 7.3, 67.81, 8, 67.79);
    private static final Slice EAST_TURN = level(343.25, 400.5, 74, -52, 9.7, 5.7);
    private static final Slice RETURN_TURN = bank(279.8, 348.5, 73.04, -37, 4, 73.05, 9.75, 73.0);

    private static final List<Slice> MAIN_DECK = List.of(
            FINISH,
            level(229, 255.75, 76, -30, 7.8, 7.5),
            level(218, 237, 76, -32, 7.8, 7.3),
            level(211.25, 228.5, 76, -53, 8, 7.3),
            FIRST_BEND,
            level(191, 223.75, 76, -104, 8.1, 7.4),
            level(181, 227.75, 76, -117, 8.5, 6.9),
            bank(171.9, 233.75, 75.97, -129, 8.2, 75.99, 7.1, 76),
            bank(163.8, 241, 74.38, -133, 6.2, 74.74, 1.4, 74.3),
            bank(156, 248, 71.84, -127, 4.1, 71.97, 3.3, 71.73),
            bank(147, 253.5, 69.25, -119, 3.8, 69.23, 3.6, 69.26),
            level(137.75, 259.25, 68, -124, 3.6, 3.8),
            level(128.75, 265.25, 68, -122, 3.1, 4.3),
            level(119, 270.4, 68, -116, 3.55, 4.05),
            NARROW_WEST,
            level(100.25, 281.25, 68, -123, 3.8, 3.55),
            level(91, 287.25, 68, -122, 3.6, 4.1),
            level(83.6, 291.75, 68, -121, 3.4, 4),
            level(79.9, 294, 68, -122, 3.4, 4),
            level(76.25, 296.3, 68, -122, 3.1, 12.15),
            level(72.5, 298.75, 68, -125, 3.65, 12),
            level(67.6, 302.9, 68, -139, 5.35, 10.5),
            level(64.2, 308.45, 68, -155, 7.55, 8.8),
            level(61.5, 316.75, 68, -170, 11.55, 5.5),
            level(61.15, 321.1, 68, -180, 12.5, 3.5),
            level(62.1, 327.55, 68, 163, 13, 2.4),
            level(64, 332.75, 68, 160, 5.5, 2.6),
            WEST_TURN,
            level(69.6, 348, 68, 161, 4.5, 2.8),
            level(73.25, 358.25, 68, 160, 4.3, 3.1),
            level(80.75, 378.75, 68, 159, 3.8, 3.6),
            level(84.6, 388.9, 68, 158, 3.35, 4.05),
            level(89, 398.9, 68, 152, 5.4, 5.1),
            level(94.85, 408.1, 68, 150, 8, 7.5),
            LOWER_TUNNEL,
            level(105.25, 439, 68, 164, 7.8, 7.5),
            level(108.65, 449.4, 68, 159, 7.7, 7.3),
            level(114.1, 458.75, 68, 135, 7.3, 7.75),
            level(123.1, 464.8, 68, 106, 8, 7.3),
            level(133.8, 464.4, 68, 81, 7.5, 7.75),
            NORTH_TURN,
            level(173.25, 449, 68, 35, 7.8, 8),
            level(179.9, 440.4, 68, 37, 7.3, 8),
            level(186.5, 431.5, 68, 43, 7.3, 8),
            level(195.5, 426.1, 68, 76, 7, 8),
            level(206.4, 426, 68, 100, 7.55, 8),
            INTERIOR,
            level(238, 433.8, 67.34, 104, 7.3, 8),
            level(248.65, 436.4, 66.32, 104, 7.25, 8),
            level(270, 441.6, 64.1, 104, 7.3, 8),
            bank(280.25, 444.1, 63.08, 105, 7.3, 63.06, 8, 63.1),
            bank(286.4, 446.1, 62.48, 110, 7.8, 62.44, 7.5, 62.56),
            bank(290.45, 447.75, 62.7, 116, 8.5, 63.07, 7, 62.53),
            bank(294.3, 449.75, 63.92, 118, 9.8, 64.77, 6.05, 63.38),
            bank(300, 452.65, 66.25, 113, 11, 66.87, 4.55, 65.98),
            bank(306.15, 454.8, 68.60, 106, 11.5, 68.71, 3.8, 68.57),
            bank(310.25, 455.85, 70.18, 102, 11.5, 70.01, 3.8, 70.24),
            bank(314.5, 456.6, 71.33, 99, 11.3, 71.13, 4, 71.39),
            level(320.9, 457.2, 71.5, 91, 10.75, 4.25),
            level(331.45, 455.45, 71.5, 68, 10.75, 4.25),
            level(340.45, 449.5, 71.5, 46, 11, 4.25),
            level(346.9, 440.75, 71.5, 28, 11.7, 3.9),
            bank(349.35, 434.75, 72.01, 16, 12.2, 71.96, 3.05, 72.02),
            bank(350.3, 430.5, 72.85, 9, 12.2, 72.58, 3.05, 72.92),
            bank(350.8, 426.2, 73.68, 5, 11.75, 73.28, 3.8, 73.76),
            level(351.1, 419.75, 74, 1, 10.75, 4.55),
            level(349.95, 409.1, 74, -22, 10.75, 4.55),
            EAST_TURN,
            level(333.6, 395.7, 74, -72, 8, 7.25),
            bank(323.15, 392.75, 75.42, -76, 8.25, 75.45, 7, 75.40),
            level(312.65, 389.85, 76, -71, 7.6, 7.75),
            level(303, 384.85, 76, -50, 5.3, 10.4),
            level(296.4, 376.25, 76, -30, 4, 11.2),
            bank(291.5, 366.5, 75.53, -25, 5, 75.47, 6.5, 75.59),
            bank(286.55, 356.95, 74.30, -32, 5.5, 74.31, 5.75, 74.28),
            RETURN_TURN,
            level(277.65, 338, 73, -18, 7.75, 7.75),
            level(276.6, 335.9, 73, -30, 7.25, 7.55),
            level(272.25, 328.6, 73, -31, 7.75, 7.5),
            level(261.1, 309.85, 73.08, -31, 7.75, 7.5),
            level(258.9, 306.1, 73.69, -31, 7.75, 7.5),
            level(255.65, 300.65, 75.08, -31, 7.75, 7.5),
            level(250.1, 291.35, 76, -31, 7.75, 7.5),
            level(247, 287, 76, -30, 7.4, 8),
            FINISH);

    static final List<Pose> RECOVERY_SPOTS = List.of(
            START_GRID.getFirst(),
            pose(221.25, 250.5, 76, -2.1),
            pose(132.1, 265.65, 68, 2.61),
            pose(64.2, 327.9, 68, 1.24),
            pose(93.7, 404.2, 68, 1.24),
            pose(161.7, 457.3, 68, -.40),
            pose(206.3, 426.3, 68, .18),
            pose(337, 450.8, 71.5, -1.06),
            pose(306.75, 388.2, 76, -2.14),
            pose(276.6, 335.9, 73, -2.1));

    // Signed lateral edges in blocks from each existing gate midpoint. R43 stations
    // 30/80/120/160/200/240/320/360/0 were projected onto these planes; keep the larger
    // fitted road edge where the native deck has demonstrated support. At North Turn,
    // stop at the road instead of treating the lower side bank as a second track.
    private static final List<Checkpoint> CHECKPOINTS = List.of(
            new Checkpoint(FIRST_BEND, -5.9, 5.95, ROAD_HEADROOM, null),
            // These lower roads stay below their separate upper decks, with a gap in credit.
            new Checkpoint(NARROW_WEST, -2.9, 2.95, 5.125, opening(3.2, 8.75, 64.25, 69.25)),
            new Checkpoint(WEST_TURN, -3, 2.82, ROAD_HEADROOM, opening(-8, -2.75, 62.5, 71)),
            new Checkpoint(LOWER_TUNNEL, -5.85, 6, 4.25, opening(-.75, 1.8, 64, 69.5)),
            new Checkpoint(NORTH_TURN, -5.75, 5.9, ROAD_HEADROOM, opening(-5.5, 0, 64, 70)),
            new Checkpoint(INTERIOR, -5.9, 5.95, ROAD_HEADROOM, opening(-3, 3, 64, 71)),
            new Checkpoint(EAST_TURN, -6, 6.05, ROAD_HEADROOM, null),
            new Checkpoint(RETURN_TURN, -5.35, 5.16, ROAD_HEADROOM, opening(1.5, 6.25, 67.5, 74)),
            new Checkpoint(FINISH, -5.9, 5.95, ROAD_HEADROOM, null));

    static final List<Gate> GATES = CHECKPOINTS.stream().map(Checkpoint::gate).toList();
    static final List<List<Vec3>> RANK_LEGS = rankLegs();
    static final RilgarTrackGeometry GEOMETRY = buildGeometry();

    private RilgarTrackLayout() {}

    private static RilgarTrackGeometry buildGeometry() {
        var patches = new ArrayList<Patch>();
        addDeck(patches, MAIN_DECK, 0.42);
        addRamps(patches);
        addUpperWest(patches);
        addUpperReturn(patches);
        return new RilgarTrackGeometry(patches);
    }

    private static void addRamps(List<Patch> patches) {
        addBranch(patches,
                level(227.6, 252, 76, -30, .7, 2.85),
                level(225, 247.5, 77, -30, .9, 2.65),
                level(223.4, 244.7, 78, -30, .9, 2.65));
        addBranch(patches,
                level(90.5, 287.3, 68, -122, 1.4, .25),
                level(87, 289.5, 68.69, -122, 1.4, .25),
                level(85.3, 290.55, 69.22, -122, 1.35, .45),
                level(83.45, 291.7, 69.93, -122, 1.15, .45));
        addBranch(patches,
                level(67.4, 319, 68, 160, 1.35, .25),
                level(69, 323.5, 68.85, 160, 1.4, .4),
                level(70.2, 326.85, 69.95, 160, 1.35, .4));
        addBranch(patches,
                level(66.45, 346.45, 68, 160, 1.35, .45),
                level(68, 350.8, 68.85, 160, 1.15, .45),
                level(69.15, 354, 69.93, 160, 1.15, .45));
        addBranch(patches,
                level(211.4, 427.75, 68, 104, 3.6, 3.8),
                level(218, 429.65, 70.45, 104, 4, 3.35),
                level(223.4, 431, 72.51, 104, 4, 3.35),
                level(225.9, 431.65, 73.43, 104, 4, 3.35));
        addBranch(patches,
                level(243.6, 442.65, 66.65, 104, .9, .9),
                level(247.8, 443.7, 67.36, 104, .9, .9),
                level(251.75, 444.7, 68.62, 104, .9, .9));
    }

    private static void addUpperWest(List<Patch> patches) {
        addBranch(patches,
                level(155.5, 239.55, 76.83, -120, 3.55, 3.75),
                level(150.3, 242.6, 77.84, -120, 3.55, 3.75),
                level(147.25, 244.35, 78.43, -120, 3.55, 3.75));
        // Keep the original breaks in upper support open. The lower road is built independently.
        addBranch(patches,
                level(124.7, 256.15, 76, -118, 4.9, 2.4),
                level(118.6, 259.9, 76, -124, 4.7, 2.5),
                level(108.55, 266.75, 76, -123, 4.1, 3.3),
                level(98.3, 273.05, 74.21, -121, 3.8, 3.5),
                level(88, 279.1, 71.73, -121, 3.8, 3.5),
                level(77.8, 285.25, 69.25, -121, 3.8, 3.5),
                level(69.45, 293.4, 68, -153, 4.75, 5.5));
        addBranch(patches,
                level(83.3, 360.3, 75.11, 152, 3.75, 3.65),
                level(89.35, 370.8, 76, 159, 1.1, 6.1),
                level(89.95, 382.8, 76, 178, 4.5, 3),
                level(91.2, 388.7, 76, 168, 5, 2.3),
                level(91.95, 394.6, 76, 174, .23, 1.1));
        addBranch(patches,
                level(94, 406.65, 76, 165, 1.5, 2.5),
                level(97.85, 418.15, 76, 161, 1.55, 1.8),
                level(101.75, 429.6, 76.43, 161, 1.55, 1.75),
                level(102.85, 432.8, 77, 160, 1.5, 1.7));
        addBranch(patches,
                level(107.55, 453, 77, 164, 6.2, 1.1),
                level(115.2, 461.95, 77, 117, 5.05, 2.3),
                level(117.35, 462.95, 77, 114, 4.4, 2.75));
        addBranch(patches,
                level(126.55, 466.2, 77, 96, 4.55, 2.75),
                level(131.25, 465.8, 77, 78, 4.15, 3),
                level(136.05, 464.3, 77, 70, 3.75, 3.5));
        addBranch(patches,
                level(163.25, 451.2, 68.1, 58, 1.2, 1.65),
                bank(167.75, 446.85, 70.5, 38, 1.35, 70.40, 1.75, 70.62),
                level(171.45, 442.25, 71.91, 40, 1.8, 1.6));
        addBranch(patches,
                level(182.25, 427.85, 73, 41, 1.55, 1.55),
                level(186, 424.75, 73, 56, 1.8, 1.5),
                level(192.4, 421.3, 73, 69, 1.6, 1.75));
    }

    private static void addUpperReturn(List<Patch> patches) {
        addBranch(patches,
                level(301.35, 372.3, 76, -14, 2.25, 1.3),
                level(299.15, 367.1, 75.87, -15, 2, .23),
                level(294.75, 356.75, 77.4, -32, .68, 2.8),
                level(288.75, 347.45, 80.2, -30, .45, 3.05),
                level(287.05, 344.7, 81.35, -35, .45, 3.05));
    }

    private static void addBranch(List<Patch> patches, Slice... sections) {
        addDeck(patches, List.of(sections), 0.30);
    }

    private static void addDeck(List<Patch> patches, List<Slice> sections, double depth) {
        for (int i = 1; i < sections.size(); i++) {
            Slice a = sections.get(i - 1);
            Slice b = sections.get(i);
            addQuad(patches, a.left, a.center, b.center, b.left, depth);
            addQuad(patches, a.center, a.right, b.right, b.center, depth);
        }
    }

    private static void addQuad(List<Patch> patches, Vec3 a, Vec3 b, Vec3 c, Vec3 d, double depth) {
        patches.add(Patch.deck(a, b, c, depth));
        patches.add(Patch.deck(a, c, d, depth));
    }

    private static Slice level(double x, double y, double z, double leftDegrees, double rightWidth, double leftWidth) {
        return bank(x, y, z, leftDegrees, rightWidth, z, leftWidth, z);
    }

    private static Slice bank(double x, double y, double z, double leftDegrees,
                              double rightWidth, double rightZ, double leftWidth, double leftZ) {
        double radians = Math.toRadians(leftDegrees);
        double lx = Math.cos(radians);
        double ly = Math.sin(radians);
        return new Slice(sourceToWorld(x + lx * leftWidth, y + ly * leftWidth, leftZ),
                sourceToWorld(x, y, z), sourceToWorld(x - lx * rightWidth, y - ly * rightWidth, rightZ));
    }

    private static Pose pose(double x, double y, double z, double yawRadians) {
        var feet = sourceToWorld(x, y, z);
        return new Pose(new Vec3(feet.x, Math.round(feet.y * 8) / 8.0, feet.z), sourceToWorldYaw(yawRadians));
    }

    private static Gate.Opening opening(double rightEdge, double leftEdge, double minY, double maxY) {
        return new Gate.Opening(rightEdge - CHECKPOINT_EDGE_MARGIN, leftEdge + CHECKPOINT_EDGE_MARGIN, minY, maxY);
    }

    private static List<List<Vec3>> rankLegs() {
        var legs = new ArrayList<List<Vec3>>();
        var leg = new ArrayList<Vec3>();
        var next = 0;
        leg.add(GATES.getLast().center());
        for (Slice section : MAIN_DECK.subList(1, MAIN_DECK.size())) {
            if (section == CHECKPOINTS.get(next).slice) {
                var endpoint = GATES.get(next++).center();
                leg.add(endpoint);
                legs.add(List.copyOf(leg));
                leg = new ArrayList<>();
                leg.add(endpoint);
            } else {
                leg.add(section.center);
            }
        }
        return List.copyOf(legs);
    }

    private record Slice(Vec3 left, Vec3 center, Vec3 right) {}

    private record Checkpoint(Slice slice, double rightEdge, double leftEdge, double rise,
                              @Nullable Gate.Opening alternate) {
        Gate gate() {
            var edge = slice.left.subtract(slice.right);
            var midpoint = slice.left.lerp(slice.right, .5);
            var forward = new Vec3(-edge.z, 0, edge.x);
            double roadTop = Math.max(slice.left.y, slice.right.y) + rise;
            // Stacked shortcut decks retain the original air gap between their two timing windows.
            if (alternate == null || alternate.minY() <= roadTop) roadTop += CHECKPOINT_EXTRA_HEADROOM;
            var road = opening(rightEdge, leftEdge, Math.min(slice.left.y, slice.right.y) - 0.5, roadTop);
            var upper = alternate == null ? null : new Gate.Opening(alternate.minLateral(), alternate.maxLateral(),
                    alternate.minY(), alternate.maxY() + CHECKPOINT_EXTRA_HEADROOM);
            return new Gate(new Vec3(midpoint.x, slice.center.y, midpoint.z), forward, road, upper);
        }
    }
}
